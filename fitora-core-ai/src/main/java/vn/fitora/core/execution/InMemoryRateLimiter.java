package vn.fitora.core.execution;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongSupplier;

/**
 * Per-instance in-memory token-bucket rate limiter with monotonic refill and bounded stale eviction.
 */
public final class InMemoryRateLimiter implements RateLimiter {
    private static final int DEFAULT_MAX_KEYS = 10_000;

    public record Policy(int limit, Duration window) {
        public Policy {
            if (limit < 1) throw new IllegalArgumentException("limit must be at least 1");
            Objects.requireNonNull(window, "window");
            if (window.isNegative() || window.isZero()) {
                throw new IllegalArgumentException("window must be positive");
            }
        }
    }

    private final Map<String, Policy> policies;
    private final LongSupplier clock;
    private final int maxKeys;
    private final ConcurrentMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public InMemoryRateLimiter(Map<String, Policy> policies) {
        this(policies, System::nanoTime, DEFAULT_MAX_KEYS);
    }

    InMemoryRateLimiter(Map<String, Policy> policies, LongSupplier clock, int maxKeys) {
        this.policies = Map.copyOf(Objects.requireNonNull(policies, "policies"));
        this.clock = Objects.requireNonNull(clock, "clock");
        if (maxKeys < 1) throw new IllegalArgumentException("maxKeys must be at least 1");
        this.maxKeys = maxKeys;
    }

    @Override
    public RateLimitDecision tryConsume(String scope, String key) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(key, "key");
        Policy policy = policies.get(scope);
        if (policy == null) {
            return RateLimitDecision.unlimited();
        }
        long now = clock.getAsLong();
        if (buckets.size() >= maxKeys) {
            evictStale(now);
        }
        String bucketKey = scope + ":" + key;
        Bucket bucket = buckets.computeIfAbsent(bucketKey, k -> new Bucket(policy.limit(), policy.window().toNanos(), now));
        return bucket.tryConsume(policy.limit(), policy.window().toNanos(), now);
    }

    int trackedKeys() {
        return buckets.size();
    }

    private void evictStale(long now) {
        buckets.entrySet().removeIf(entry -> entry.getValue().isStale(now));
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefillNanos;
        private volatile long lastAccessNanos;
        private final long staleAfterNanos;

        private Bucket(int limit, long windowNanos, long now) {
            this.tokens = limit;
            this.lastRefillNanos = now;
            this.lastAccessNanos = now;
            this.staleAfterNanos = windowNanos > Long.MAX_VALUE / 2 ? Long.MAX_VALUE : windowNanos * 2;
        }

        private synchronized RateLimitDecision tryConsume(int limit, long windowNanos, long now) {
            long elapsed = Math.max(0L, now - lastRefillNanos);
            double refillPerNano = (double) limit / (double) windowNanos;
            tokens = Math.min(limit, tokens + elapsed * refillPerNano);
            lastRefillNanos = now;
            lastAccessNanos = now;
            if (tokens >= 1.0) {
                tokens -= 1.0;
                return new RateLimitDecision(true, limit, (int) Math.floor(tokens), 0L);
            }
            double nanosNeeded = (1.0 - tokens) / refillPerNano;
            long retryAfter = Math.max(1L, (long) Math.ceil(nanosNeeded / 1_000_000_000.0));
            return new RateLimitDecision(false, limit, 0, retryAfter);
        }

        private boolean isStale(long now) {
            return Math.max(0L, now - lastAccessNanos) >= staleAfterNanos;
        }
    }
}
