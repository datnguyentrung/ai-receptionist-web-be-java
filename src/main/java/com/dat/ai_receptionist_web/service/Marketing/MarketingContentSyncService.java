package com.dat.ai_receptionist_web.service.Marketing;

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
        if(ids==null)return;
        for(UUID id:ids) {
            syncContent(id);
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
        Claim claim=transactions.execute(tx->claim(id));
        if(claim==null)return;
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
            return;
        }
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
        var s=new MarketingContentMetricSnapshot();
        s.setMarketingContent(c);
        s.setCapturedAt(now);
        s.setViewCount(metrics.viewCount());
        s.setLikeCount(metrics.likeCount());
        s.setCommentCount(metrics.commentCount());
        s.setShareCount(metrics.shareCount());
        s.setReachCount(metrics.reachCount());
        snapshots.save(s);
    }
    public static LocalDateTime nextSync(LocalDateTime published,LocalDateTime now) {
        long days=Duration.between(published,now).toDays();
        return days<7?now.plusHours(6):days<30?now.plusHours(24):days<90?now.plusDays(7):null;
    }
}
