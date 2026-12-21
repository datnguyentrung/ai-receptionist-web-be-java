package com.dat.ai_receptionist_web.cache;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

import java.util.Collection;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * {@link CacheManager} decorator that gates Redis cache operations behind
 * {@link RedisCircuitBreaker} and bypasses keys containing
 * {@link TenantCacheEpoch#UNAVAILABLE_TOKEN} ({@code "e-1"}).
 */
public class CircuitBreakingCacheManager implements CacheManager {
    private final CacheManager delegate;
    private final RedisCircuitBreaker circuitBreaker;
    private final ConcurrentMap<String, Cache> caches = new ConcurrentHashMap<>();

    public CircuitBreakingCacheManager(CacheManager delegate, RedisCircuitBreaker circuitBreaker) {
        this.delegate = Objects.requireNonNull(delegate, "delegate CacheManager must not be null");
        this.circuitBreaker = circuitBreaker;
    }

    @Override
    public Cache getCache(String name) {
        Cache raw = delegate.getCache(name);
        if (raw == null) {
            return null;
        }
        return caches.computeIfAbsent(name, key -> new CircuitBreakingCache(raw, circuitBreaker));
    }

    @Override
    public Collection<String> getCacheNames() {
        return delegate.getCacheNames();
    }

    public CacheManager getDelegate() {
        return delegate;
    }

    static final class CircuitBreakingCache implements Cache {
        private final Cache delegate;
        private final RedisCircuitBreaker circuitBreaker;

        CircuitBreakingCache(Cache delegate, RedisCircuitBreaker circuitBreaker) {
            this.delegate = delegate;
            this.circuitBreaker = circuitBreaker;
        }

        @Override
        public String getName() {
            return delegate.getName();
        }

        @Override
        public Object getNativeCache() {
            return delegate.getNativeCache();
        }

        @Override
        public ValueWrapper get(Object key) {
            if (shouldBypassKey(key) || !allowRequest()) {
                return null;
            }
            try {
                ValueWrapper result = delegate.get(key);
                recordSuccess();
                return result;
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        @Override
        public <T> T get(Object key, Class<T> type) {
            if (shouldBypassKey(key) || !allowRequest()) {
                return null;
            }
            try {
                T result = delegate.get(key, type);
                recordSuccess();
                return result;
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        @Override
        public <T> T get(Object key, Callable<T> valueLoader) {
            if (shouldBypassKey(key) || !allowRequest()) {
                try {
                    return valueLoader.call();
                } catch (RuntimeException ex) {
                    throw ex;
                } catch (Exception ex) {
                    throw new ValueRetrievalException(key, valueLoader, ex);
                }
            }
            try {
                T result = delegate.get(key, valueLoader);
                recordSuccess();
                return result;
            } catch (ValueRetrievalException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        @Override
        public void put(Object key, Object value) {
            if (shouldBypassKey(key) || !allowRequest()) {
                return;
            }
            try {
                delegate.put(key, value);
                recordSuccess();
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            if (shouldBypassKey(key) || !allowRequest()) {
                return null;
            }
            try {
                ValueWrapper result = delegate.putIfAbsent(key, value);
                recordSuccess();
                return result;
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        @Override
        public void evict(Object key) {
            if (!allowRequest()) {
                return;
            }
            try {
                delegate.evict(key);
                recordSuccess();
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        @Override
        public void clear() {
            if (!allowRequest()) {
                return;
            }
            try {
                delegate.clear();
                recordSuccess();
            } catch (RuntimeException ex) {
                recordFailure();
                throw ex;
            }
        }

        private boolean allowRequest() {
            return circuitBreaker == null || circuitBreaker.allowRequest();
        }

        private void recordSuccess() {
            if (circuitBreaker != null) {
                circuitBreaker.recordSuccess();
            }
        }

        private void recordFailure() {
            if (circuitBreaker != null) {
                circuitBreaker.recordFailure();
            }
        }

        static boolean shouldBypassKey(Object key) {
            if (key == null) {
                return false;
            }
            return String.valueOf(key).contains(TenantCacheEpoch.UNAVAILABLE_TOKEN);
        }
    }
}
