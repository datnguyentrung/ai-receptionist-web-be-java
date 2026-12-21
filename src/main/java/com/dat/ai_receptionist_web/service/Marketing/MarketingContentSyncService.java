package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.beans.factory.annotation.Value;
import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
@Slf4j
@Service
@RequiredArgsConstructor
public class MarketingContentSyncService {
    private final MarketingContentRepository contents;
    private final MarketingContentMetricSnapshotRepository snapshots;
    private final MarketingAccessService access;
    private final TransactionTemplate transactions;
    private final NamedParameterJdbcTemplate jdbc;
    private final List<MarketingMetricProvider> providers;
    private final RateLimitingService limiter;
    private final MarketingTokenCipher cipher;
    private final MarketingManualSyncPolicy manualSync;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine notificationEngine;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    @Value("${marketing.sync.batch-size:25}")
    private int batchSize;
    @Value("${marketing.sync.provider-requests-per-minute:20}")
    private int providerRequestsPerMinute=20;
    @Value("${marketing.sync.lease-seconds:600}")
    private int leaseSeconds=600;
    public record Accepted(String status,String reason,OffsetDateTime nextManualSyncAt,OffsetDateTime serverTime) {
    }
    private record Claim(UUID id,long version,MarketingPlatform platform,String postId,String accountId,UUID socialAccountId,long accountVersion,String credential) {
        @Override public String toString(){return "SyncClaim["+id+",REDACTED]";}
    }
    public Accepted request(UUID id) {
        return transactions.execute(tx-> {
            access.content(id);
            var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
            var now=manualSync.now();
            String reason=ineligibilityReason(c);
            if(reason!=null)return new Accepted("UNAVAILABLE",reason,null,now);
            var next=manualSync.nextAllowedAt(c);
            if(next!=null && next.isAfter(now)) return new Accepted("COOLDOWN","MANUAL_SYNC_COOLDOWN",next,now);
            c.setLastManualSyncRequestedAt(now.toLocalDateTime());
            c.setNextSyncAt(now.toLocalDateTime());
            c.setSyncStatus(MarketingSyncStatus.PENDING);
            return new Accepted("ACCEPTED",null,manualSync.nextAllowedAt(c),now);
        });
    }
    public void poll() {
        var ids=transactions.execute(tx->contents.findDueSyncIds(access.tenant(),LocalDateTime.now(),Math.max(1,Math.min(batchSize,100))));
        if(ids==null||ids.isEmpty())return;
        boolean updated=false;
        for(UUID id:ids) {
            if(syncContentInternal(id)) {
                updated=true;
            }
        }
        if(updated && cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
    public void triggerAsync(UUID id) {
        UUID tenantId=access.tenant();
        Thread.ofVirtual().name("marketing-sync-"+id).start(()->{
            try {
                com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(tenantId,()->syncContent(id));
            } catch(RuntimeException e) {
                log.warn("Async marketing content sync failed contentId={}",id,e);
            }
        });
    }
    public void syncContent(UUID id) {
        if(syncContentInternal(id) && cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }
    private boolean syncContentInternal(UUID id) {
        Claim claim=transactions.execute(tx->claim(id));
        if(claim==null)return false;
        MarketingMetricProvider.Metrics result=null;
        MarketingMetricProvider.Failure failure=null;
        try {
            if(!limiter.allowDistributed("marketing-provider",access.tenant()+":"+claim.platform(),Math.max(1,providerRequestsPerMinute),
            Duration.ofMinutes(1)))throw new MarketingMetricProvider.Failure("RATE_LIMITED", Duration.ofMinutes(1),true);
            result=providers.stream().filter(p->p.platform()==claim.platform()).findFirst().orElseThrow().fetch(claim.postId(),
            claim.accountId(),cipher.decrypt(access.tenant(),claim.socialAccountId(),claim.credential()));
            if(result==null)throw new IllegalStateException("Empty provider response");
        }
        catch(MarketingMetricProvider.Failure e) {
            failure=e;
        }
        catch(IllegalArgumentException e) {
            failure=new MarketingMetricProvider.Failure("PROVIDER_METRICS_UNAVAILABLE",null,false);
        }
        catch(IllegalStateException e) {
            failure=new MarketingMetricProvider.Failure("CREDENTIAL_CONFIGURATION_ERROR",null,false);
        }
        catch(RuntimeException e) {
            failure=new MarketingMetricProvider.Failure("PROVIDER_REQUEST_FAILED",null,true);
        }
        var metrics=result;
        var error=failure;
        transactions.executeWithoutResult(tx->finish(claim,metrics,error));
        return true;
    }
    private Claim claim(UUID id) {
        var c=contents.lock(access.tenant(),id).orElse(null);
        if(c==null||c.getNextSyncAt()==null||c.getNextSyncAt().isAfter(LocalDateTime.now()))return null;
        String reason=ineligibilityReason(c);
        if(reason!=null) {
            c.setNextSyncAt(null);
            c.setSyncStatus(MarketingSyncStatus.UNSUPPORTED);
            c.setLastSyncError(reason);
            return null;
        }
        c.setNextSyncAt(LocalDateTime.now().plusSeconds(Math.max(60,leaseSeconds)));
        contents.flush();
        var a=c.getMarketingSocialAccount();
        return new Claim(id,c.getVersion(),c.getPlatform(),c.getExternalPostId(),a.getExternalAccountId(),a.getMarketingSocialAccountId(),a.getVersion(),a.getAccessTokenEncrypted());
    }
    private boolean eligible(MarketingContent c) {
        return ineligibilityReason(c)==null;
    }
    private String ineligibilityReason(MarketingContent c) {
        if(c.getStatus()!=MarketingContentStatus.PUBLISHED)return "CONTENT_NOT_PUBLISHED";
        var a=c.getMarketingSocialAccount();
        if(a==null)return "SOCIAL_ACCOUNT_NOT_LINKED";
        if(!a.isActive())return "SOCIAL_ACCOUNT_DISABLED";
        if(a.getAccessTokenEncrypted()==null||a.getAccessTokenEncrypted().isBlank())return "SOCIAL_ACCOUNT_TOKEN_MISSING";
        if(providers.stream().noneMatch(p->p.platform()==c.getPlatform()&&p.available(a.getAccessTokenEncrypted())))return "PROVIDER_NOT_CONFIGURED";
        return null;
    }
    private void finish(Claim claim,MarketingMetricProvider.Metrics metrics,MarketingMetricProvider.Failure failure) {
        var c=contents.lock(access.tenant(),claim.id()).orElse(null);
        if(c==null||c.getVersion()!=claim.version()||!eligible(c)||
            !Objects.equals(c.getMarketingSocialAccount().getMarketingSocialAccountId(),claim.socialAccountId())||
            c.getMarketingSocialAccount().getVersion()!=claim.accountVersion())return;
        var now=LocalDateTime.now();
        if(failure!=null) {
            int count=c.getSyncFailureCount()+1;
            c.setSyncFailureCount(count);
            c.setSyncStatus(MarketingSyncStatus.FAILED);
            c.setLastSyncError(failure.safeCode());
            long delay=Math.min(86400,60L*(1L<<Math.min(count,10)))+ThreadLocalRandom.current().nextLong(30);
            if(failure.retryAfter()!=null)delay=Math.max(delay,failure.retryAfter().getSeconds());
            c.setNextSyncAt(failure.retryable()?now.plusSeconds(delay):null);
            publishSyncFailureNotification(c, failure.safeCode(), count);
            return;
        }
        long previousViews = c.getViewCount();
        if(metrics.thumbnailUrl()!=null&&!metrics.thumbnailUrl().isBlank())c.setThumbnailUrl(metrics.thumbnailUrl());
        c.setViewCount(metrics.viewCount());
        c.setLikeCount(metrics.likeCount());
        c.setCommentCount(metrics.commentCount());
        c.setShareCount(metrics.shareCount());
        c.setReachCount(metrics.reachCount());
        c.setLastSyncedAt(now);
        c.setNextSyncAt(nextSync(c.getPublishedAt(),now));
        c.setSyncFailureCount(0);
        c.setLastSyncError(null);
        c.setSyncStatus(MarketingSyncStatus.SUCCESS);
        if (c.getMarketingSocialAccount() != null) {
            c.getMarketingSocialAccount().setConsecutiveSyncFailures(0);
            c.getMarketingSocialAccount().setLastSyncErrorCode(null);
        }
        var s=new MarketingContentMetricSnapshot();
        s.setMarketingContent(c);
        s.setCapturedAt(now);
        s.setViewCount(metrics.viewCount());
        s.setLikeCount(metrics.likeCount());
        s.setCommentCount(metrics.commentCount());
        s.setShareCount(metrics.shareCount());
        s.setReachCount(metrics.reachCount());
        MarketingContentMetricSnapshot savedSnapshot = snapshots.save(s);
        publishViralIfThresholdMet(c, savedSnapshot, previousViews);
    }

    private void publishSyncFailureNotification(MarketingContent c, String errorCode, int failureCount) {
        if (notificationEngine == null) {
            return;
        }
        boolean authError = errorCode != null && (errorCode.contains("AUTH") || errorCode.contains("TOKEN")
                || errorCode.contains("CREDENTIAL") || errorCode.contains("UNAUTHORIZED"));
        var account = c.getMarketingSocialAccount();
        if (authError && account != null) {
            account.setConsecutiveSyncFailures(account.getConsecutiveSyncFailures() + 1);
            account.setLastSyncErrorCode(errorCode);
            notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_SOCIAL_ACCOUNT_AUTH_FAILED,
                    null,
                    account.getMarketingSocialAccountId().toString(),
                    "MK10:" + account.getMarketingSocialAccountId() + ":" + errorCode,
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.permissions("MARKETING_SOCIAL_ACCOUNT_READ"),
                    Map.of("accountDisplayName", account.getDisplayName()),
                    Map.of("marketingSocialAccountId", account.getMarketingSocialAccountId()),
                    null));
        } else if (failureCount == 3) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("marketingContentId", c.getMarketingContentId());
            if (account != null) {
                payload.put("marketingSocialAccountId", account.getMarketingSocialAccountId());
            }
            notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_CONTENT_SYNC_FAILED,
                    null,
                    c.getMarketingContentId().toString(),
                    "MK09:" + c.getMarketingContentId(),
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.permissions("MARKETING_CONTENT_READ"),
                    Map.of(
                            "contentTitle", c.getTitle() != null ? c.getTitle() : "Nội dung",
                            "failureCount", failureCount),
                    payload,
                    null));
        }
    }

    private void publishViralIfThresholdMet(MarketingContent c, MarketingContentMetricSnapshot snap, long previousViews) {
        if (notificationEngine == null || snap.getViewCount() < 1000) {
            return;
        }
        long base = Math.max(previousViews, 1);
        long growthPct = ((snap.getViewCount() - previousViews) * 100) / base;
        if (growthPct < 50) {
            return;
        }
        var recipients = com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.permissions("MARKETING_CONTENT_READ");
        notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_CONTENT_VIRAL,
                null,
                c.getMarketingContentId().toString(),
                "MK06:" + c.getMarketingContentId() + ":" + (snap.getViewCount() / 1000),
                recipients,
                Map.of(
                        "contentTitle", c.getTitle() != null ? c.getTitle() : "Nội dung",
                        "viewCountLabel", String.valueOf(snap.getViewCount()),
                        "growthPercentLabel", growthPct + "%",
                        "windowLabel", "24 giờ"),
                Map.of(
                        "marketingContentId", c.getMarketingContentId(),
                        "metricSnapshotId", snap.getMarketingContentMetricSnapshotId()),
                null));
    }
    public static LocalDateTime nextSync(LocalDateTime published,LocalDateTime now) {
        long days=Duration.between(published,now).toDays();
        return days<7?now.plusHours(6):days<30?now.plusHours(24):days<90?now.plusDays(7):null;
    }
}
