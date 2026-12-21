package com.dat.ai_receptionist_web.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Simple JVM-local single-flight helper that coalesces concurrent loads for the same key
 * to prevent cache stampedes. Waiters time out after a bounded interval and fall back
 * to running the loader directly so a slow leader cannot block callers indefinitely.
 */
@Component
@Slf4j
public class LocalSingleFlight {
    static final long DEFAULT_TIMEOUT_MILLIS = 3_000L;

    private final ConcurrentHashMap<String, CompletableFuture<Object>> inFlight = new ConcurrentHashMap<>();
    private final long timeoutMillis;

    public LocalSingleFlight() {
        this(DEFAULT_TIMEOUT_MILLIS);
    }

    @Autowired
    public LocalSingleFlight(@Value("${app.cache.single-flight-timeout-ms:3000}") long timeoutMillis) {
        this.timeoutMillis = timeoutMillis > 0L ? timeoutMillis : DEFAULT_TIMEOUT_MILLIS;
    }

    @SuppressWarnings("unchecked")
    public <T> T execute(String key, Supplier<T> loader) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(loader, "loader must not be null");

        CompletableFuture<Object> newFuture = new CompletableFuture<>();
        CompletableFuture<Object> existing = inFlight.putIfAbsent(key, newFuture);
        if (existing != null) {
            try {
                return (T) existing.get(timeoutMillis, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                log.warn("LocalSingleFlight timed out after {}ms waiting for key={}; executing loader directly",
                        timeoutMillis, key);
                return loader.get();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for single-flight key=" + key, ex);
            } catch (ExecutionException ex) {
                if (ex.getCause() instanceof RuntimeException runtime) {
                    throw runtime;
                }
                throw new IllegalStateException("Single-flight loader failed for key=" + key, ex.getCause());
            }
        }

        try {
            T value = loader.get();
            newFuture.complete(value);
            return value;
        } catch (Throwable ex) {
            newFuture.completeExceptionally(ex);
            throw ex;
        } finally {
            inFlight.remove(key, newFuture);
        }
    }
}
