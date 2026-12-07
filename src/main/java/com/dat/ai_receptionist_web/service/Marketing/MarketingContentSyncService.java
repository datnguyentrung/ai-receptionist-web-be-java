package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.beans.factory.annotation.Value;
import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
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
    @Value("${marketing.sync.batch-size:25}")
    private int batchSize;
    @Value("${marketing.sync.provider-requests-per-minute:20}")
    private int providerRequestsPerMinute=20;
    @Value("${marketing.sync.manual-cooldown-seconds:300}")
    private int manualCooldownSeconds=300;
    @Value("${marketing.sync.lease-seconds:600}")
    private int leaseSeconds=600;
    public record Accepted(String status,String reason) {
    }
    private record Claim(UUID id,long version,MarketingPlatform platform,String postId,String accountId,UUID socialAccountId,long accountVersion,String credential) {
        @Override public String toString(){return "SyncClaim["+id+",REDACTED]";}
    }
    public Accepted request(UUID id) {
        return transactions.execute(tx-> {
            access.content(id);
            var c=contents.lock(access.tenant(),id).orElseThrow(MarketingAccessService::missing);
            if(!eligible(c))return new Accepted("UNAVAILABLE","PROVIDER_OR_CREDENTIAL_UNAVAILABLE");
            if(c.getLastSyncedAt()!=null&&c.getLastSyncedAt().plusSeconds(Math.max(60,manualCooldownSeconds)).isAfter(LocalDateTime.now()))throw conflict("Manual sync cooldown");
            if(!limiter.allow("marketing-manual-sync",access.tenant()+":"+id,1,Duration.ofSeconds(Math.max(60,manualCooldownSeconds))))throw conflict("Manual sync cooldown");
            c.setNextSyncAt(LocalDateTime.now());
            c.setSyncStatus(MarketingSyncStatus.PENDING);
            return new Accepted("ACCEPTED",null);
        });
    }
    public void poll() {
        var ids=transactions.execute(tx->contents.findDueSyncIds(access.tenant(),Math.max(1,Math.min(batchSize,100))));
        if(ids==null)return;
        for(UUID id:ids) {
            Claim claim=transactions.execute(tx->claim(id));
            if(claim==null)continue;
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
    }
    private Claim claim(UUID id) {
        var c=contents.lock(access.tenant(),id).orElse(null);
        if(c==null||c.getNextSyncAt()==null||c.getNextSyncAt().isAfter(LocalDateTime.now()))return null;
        if(!eligible(c)) {
            c.setNextSyncAt(null);
            c.setSyncStatus(MarketingSyncStatus.UNSUPPORTED);
            c.setLastSyncError("PROVIDER_OR_CREDENTIAL_UNAVAILABLE");
            return null;
        }
        c.setNextSyncAt(LocalDateTime.now().plusSeconds(Math.max(60,leaseSeconds)));
        contents.flush();
        var a=c.getMarketingSocialAccount();
        return new Claim(id,c.getVersion(),c.getPlatform(),c.getExternalPostId(),a.getExternalAccountId(),a.getMarketingSocialAccountId(),a.getVersion(),a.getAccessTokenEncrypted());
    }
    private boolean eligible(MarketingContent c) {
        var a=c.getMarketingSocialAccount();
        return c.getStatus()==MarketingContentStatus.PUBLISHED&&a!=null&&a.isActive()&&a.getAccessTokenEncrypted()!=null&&providers.stream().anyMatch(p->p.platform()==c.getPlatform()&&p.available(a.getAccessTokenEncrypted()));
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
