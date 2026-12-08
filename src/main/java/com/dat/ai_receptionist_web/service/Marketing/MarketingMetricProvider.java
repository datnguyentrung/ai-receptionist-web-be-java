package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import java.time.Duration;
/** Providers receive a plaintext token only for the duration of an API call. */
public interface MarketingMetricProvider {
    MarketingPlatform platform();
    boolean available(String accessToken);
    void verify(String externalAccountId,String accessToken);
    record AccountProfile(String externalAccountId, String displayName, String avatarUrl,
        java.util.List<String> permissions) {}
    default AccountProfile inspectToken(String externalAccountId, String accessToken) {
        if (externalAccountId == null || externalAccountId.isBlank()) {
            throw new Failure("ACCOUNT_ID_REQUIRED", null, false);
        }
        verify(externalAccountId, accessToken);
        return new AccountProfile(externalAccountId, externalAccountId, null, java.util.List.of("VERIFIED"));
    }
    Metadata metadata(String externalPostId,String externalAccountId,String accessToken);
    record Metadata(String title,java.time.LocalDateTime publishedAt) {
    }
    record ResolvedPost(String externalPostId, String canonicalUrl, String title,
        java.time.LocalDateTime publishedAt, String thumbnailUrl) {}
    default ResolvedPost resolve(String url, String postId, String accountId, String token) {
        var m=metadata(postId,accountId,token);
        return new ResolvedPost(postId,url,m.title(),m.publishedAt(),null);
    }
    Metrics fetch(String externalPostId,String externalAccountId,String accessToken);
    record Metrics(Long viewCount,Long likeCount,Long commentCount,Long shareCount,Long reachCount,String thumbnailUrl) {
        public Metrics(Long viewCount,Long likeCount,Long commentCount,Long shareCount,Long reachCount) {
            this(viewCount,likeCount,commentCount,shareCount,reachCount,null);
        }
        public Metrics {
            for(Long n:new Long[] {
                viewCount,likeCount,commentCount,shareCount,reachCount
            })if(n!=null&&n<0)throw new IllegalArgumentException("Negative provider metric");
            if(viewCount==null&&likeCount==null&&commentCount==null&&shareCount==null&&reachCount==null)throw new IllegalArgumentException("Empty provider metrics");
        }
    }
    class Failure extends RuntimeException {
        private final String safeCode;
        private final Duration retryAfter;
        private final boolean retryable;
        public Failure(String safeCode,Duration retryAfter,boolean retryable) {
            super(safeCode);
            if(!safeCode.matches("[A-Z_]{1,80}"))throw new IllegalArgumentException("Unsafe error code");
            this.safeCode=safeCode;
            this.retryAfter=retryAfter;
            this.retryable=retryable;
        }
        public String safeCode() {
            return safeCode;
        }
        public Duration retryAfter() {
            return retryAfter;
        }
        public boolean retryable() {
            return retryable;
        }
    }
}
