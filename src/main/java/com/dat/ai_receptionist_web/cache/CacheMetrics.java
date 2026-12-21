package com.dat.ai_receptionist_web.cache;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Optional Micrometer metrics collector for cache hit/miss, invalidation outcomes,
 * errors, and operation latency. Safe no-op when no {@link MeterRegistry} is configured.
 */
@Component
public class CacheMetrics {
    private static final String UNKNOWN = "unknown";

    private final MeterRegistry meterRegistry;

    @Autowired
    public CacheMetrics(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.meterRegistry = meterRegistryProvider == null ? null : meterRegistryProvider.getIfAvailable();
    }

    public CacheMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordHit(String cacheName) {
        if (meterRegistry != null) {
            meterRegistry.counter("cache.hit", "cache", normalize(cacheName)).increment();
        }
    }

    public void recordMiss(String cacheName) {
        if (meterRegistry != null) {
            meterRegistry.counter("cache.miss", "cache", normalize(cacheName)).increment();
        }
    }

    public void recordError(String cacheName, String operation) {
        if (meterRegistry != null) {
            meterRegistry.counter(
                    "cache.error",
                    "cache", normalize(cacheName),
                    "op", normalize(operation)
            ).increment();
        }
    }

    public void recordInvalidateSuccess(String target) {
        if (meterRegistry != null) {
            meterRegistry.counter("cache.invalidate.success", "target", normalize(target)).increment();
        }
    }

    public void recordInvalidateFailure(String target) {
        if (meterRegistry != null) {
            meterRegistry.counter("cache.invalidate.failure", "target", normalize(target)).increment();
        }
    }

    public void recordLatency(String cacheName, String operation, long durationNanos) {
        if (meterRegistry != null && durationNanos >= 0L) {
            Timer.builder("cache.op.latency")
                    .tag("cache", normalize(cacheName))
                    .tag("op", normalize(operation))
                    .register(meterRegistry)
                    .record(durationNanos, TimeUnit.NANOSECONDS);
        }
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? UNKNOWN : value;
    }
}
