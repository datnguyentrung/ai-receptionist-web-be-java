package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import java.time.Duration;
/** Implementations resolve credentialRef in a secret store, enforce HTTPS, timeouts and provider Retry-After. */
public interface MarketingMetricProvider {
    MarketingPlatform platform();
    boolean available(String credentialRef);
    void verify(String externalAccountId,String credentialRef);
    Metadata metadata(String externalPostId,String externalAccountId,String credentialRef);
    record Metadata(String title,java.time.LocalDateTime publishedAt) {
    }
    Metrics fetch(String externalPostId,String externalAccountId,String credentialRef);
    record Metrics(Long viewCount,Long likeCount,Long commentCount,Long shareCount,Long reachCount) {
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
