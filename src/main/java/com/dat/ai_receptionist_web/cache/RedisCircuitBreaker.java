package com.dat.ai_receptionist_web.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Lightweight in-process circuit breaker for optional Redis cache operations.
 * <p>
 * Transitions: {@code CLOSED -> OPEN} after {@code failureThreshold} consecutive failures,
 * {@code OPEN -> HALF_OPEN} after {@code openDuration} allowing a single probe request,
 * and {@code HALF_OPEN -> CLOSED} on success or {@code HALF_OPEN -> OPEN} on failure.
 * <p>
 * Must NOT be used to weaken fail-closed security controls such as {@code RateLimitingService}.
 */
@Component
@Slf4j
public class RedisCircuitBreaker {

    public enum State {
        CLOSED,
        OPEN,
        HALF_OPEN
    }

    private final boolean enabled;
    private final int failureThreshold;
    private final long openDurationNanos;
    private final long probeTimeoutNanos;
    private final int halfOpenSuccessThreshold;
    private final LongSupplier nanoTimeSupplier;

    private State state = State.CLOSED;
    private int consecutiveFailures = 0;
    private int halfOpenSuccesses = 0;
    private long openedAtNanos = 0L;
    private boolean halfOpenProbeInFlight = false;
    private long halfOpenProbeStartedAtNanos = 0L;

    @Autowired
    public RedisCircuitBreaker(
            @Value("${app.cache.circuit-breaker.enabled:true}") boolean enabled,
            @Value("${app.cache.circuit-breaker.failure-threshold:5}") int failureThreshold,
            @Value("${app.cache.circuit-breaker.open-duration:15s}") Duration openDuration,
            @Value("${app.cache.circuit-breaker.half-open-success-threshold:3}") int halfOpenSuccessThreshold
    ) {
        this(enabled, failureThreshold, openDuration, Duration.ofSeconds(5), halfOpenSuccessThreshold, System::nanoTime);
    }

    public RedisCircuitBreaker(boolean enabled, int failureThreshold, Duration openDuration, LongSupplier nanoTimeSupplier) {
        this(enabled, failureThreshold, openDuration, Duration.ofSeconds(5), nanoTimeSupplier);
    }

    public RedisCircuitBreaker(
            boolean enabled,
            int failureThreshold,
            Duration openDuration,
            Duration probeTimeout,
            LongSupplier nanoTimeSupplier
    ) {
        this(enabled, failureThreshold, openDuration, probeTimeout, 1, nanoTimeSupplier);
    }

    public RedisCircuitBreaker(
            boolean enabled,
            int failureThreshold,
            Duration openDuration,
            Duration probeTimeout,
            int halfOpenSuccessThreshold,
            LongSupplier nanoTimeSupplier
    ) {
        this.enabled = enabled;
        this.halfOpenSuccessThreshold = Math.max(1, halfOpenSuccessThreshold);
        this.failureThreshold = Math.max(1, failureThreshold);
        Duration effectiveOpen = (openDuration == null || openDuration.isNegative())
                ? Duration.ofSeconds(15)
                : openDuration;
        Duration effectiveProbeTimeout = (probeTimeout == null || probeTimeout.isNegative() || probeTimeout.isZero())
                ? Duration.ofSeconds(5)
                : probeTimeout;
        this.openDurationNanos = effectiveOpen.toNanos();
        this.probeTimeoutNanos = effectiveProbeTimeout.toNanos();
        this.nanoTimeSupplier = Objects.requireNonNull(nanoTimeSupplier, "nanoTimeSupplier must not be null");
    }

    public boolean allowRequest() {
        if (!enabled) {
            return true;
        }
        synchronized (this) {
            if (state == State.CLOSED) {
                return true;
            }
            long now = nanoTimeSupplier.getAsLong();
            if (state == State.OPEN) {
                if (now - openedAtNanos >= openDurationNanos) {
                    state = State.HALF_OPEN;
                    halfOpenSuccesses = 0;
                    halfOpenProbeInFlight = true;
                    halfOpenProbeStartedAtNanos = now;
                    log.info("Redis circuit breaker transitioning OPEN -> HALF_OPEN for probe request");
                    return true;
                }
                return false;
            }
            // HALF_OPEN: allow only a single probe request at a time, unless the probe timed out
            if (!halfOpenProbeInFlight || (now - halfOpenProbeStartedAtNanos >= probeTimeoutNanos)) {
                halfOpenProbeInFlight = true;
                halfOpenProbeStartedAtNanos = now;
                return true;
            }
            return false;
        }
    }

    public void recordSuccess() {
        if (!enabled) {
            return;
        }
        synchronized (this) {
            if (state == State.CLOSED) {
                consecutiveFailures = 0;
                return;
            }
            if (state == State.OPEN) {
                // Late success from a request started before the circuit opened; not a valid probe.
                return;
            }
            // HALF_OPEN: require N consecutive successful probes to avoid flapping.
            halfOpenSuccesses++;
            if (halfOpenSuccesses < halfOpenSuccessThreshold) {
                halfOpenProbeInFlight = false;
                log.info("Redis circuit breaker probe succeeded ({}/{}); staying HALF_OPEN",
                        halfOpenSuccesses, halfOpenSuccessThreshold);
                return;
            }
            state = State.CLOSED;
            consecutiveFailures = 0;
            halfOpenSuccesses = 0;
            openedAtNanos = 0L;
            halfOpenProbeInFlight = false;
            halfOpenProbeStartedAtNanos = 0L;
            log.info("Redis circuit breaker transitioning HALF_OPEN -> CLOSED after {} successful probes",
                    halfOpenSuccessThreshold);
        }
    }

    public void recordFailure() {
        if (!enabled) {
            return;
        }
        synchronized (this) {
            if (state == State.HALF_OPEN) {
                state = State.OPEN;
                openedAtNanos = nanoTimeSupplier.getAsLong();
                halfOpenProbeInFlight = false;
                halfOpenSuccesses = 0;
                log.warn("Redis circuit breaker probe failed; transitioning HALF_OPEN -> OPEN");
                return;
            }
            if (state == State.OPEN) {
                return;
            }
            consecutiveFailures++;
            if (consecutiveFailures >= failureThreshold) {
                state = State.OPEN;
                openedAtNanos = nanoTimeSupplier.getAsLong();
                halfOpenProbeInFlight = false;
                log.warn("Redis circuit breaker transitioning CLOSED -> OPEN after {} consecutive failures",
                        consecutiveFailures);
            }
        }
    }

    public synchronized State getState() {
        return state;
    }

    public synchronized boolean isOpen() {
        return enabled && state == State.OPEN;
    }

    public boolean isEnabled() {
        return enabled;
    }
}
