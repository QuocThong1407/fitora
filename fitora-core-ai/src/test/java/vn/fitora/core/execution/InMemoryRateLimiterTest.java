package vn.fitora.core.execution;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryRateLimiterTest {

    @Test
    void allowsUpToLimitThenRejectsWithRetryAfterAndRefillsOverTime() {
        AtomicLong clock = new AtomicLong(0L);
        var limiter = new InMemoryRateLimiter(
                Map.of("chat", new InMemoryRateLimiter.Policy(2, Duration.ofSeconds(60))),
                clock::get, 100);

        var first = limiter.tryConsume("chat", "user-1");
        assertThat(first.allowed()).isTrue();
        assertThat(first.limit()).isEqualTo(2);
        assertThat(first.remaining()).isEqualTo(1);

        var second = limiter.tryConsume("chat", "user-1");
        assertThat(second.allowed()).isTrue();
        assertThat(second.remaining()).isZero();

        var rejected = limiter.tryConsume("chat", "user-1");
        assertThat(rejected.allowed()).isFalse();
        assertThat(rejected.remaining()).isZero();
        assertThat(rejected.retryAfterSeconds()).isEqualTo(30L);

        // Separate user has an independent bucket.
        assertThat(limiter.tryConsume("chat", "user-2").allowed()).isTrue();

        // Advance 30 seconds -> 1 token refilled.
        clock.addAndGet(Duration.ofSeconds(30).toNanos());
        var refilled = limiter.tryConsume("chat", "user-1");
        assertThat(refilled.allowed()).isTrue();
        assertThat(refilled.remaining()).isZero();
    }

    @Test
    void isolatesScopesAndReturnsUnlimitedForUnknownScope() {
        AtomicLong clock = new AtomicLong(0L);
        var limiter = new InMemoryRateLimiter(
                Map.of("chat", new InMemoryRateLimiter.Policy(1, Duration.ofSeconds(60)),
                        "auth", new InMemoryRateLimiter.Policy(1, Duration.ofSeconds(60))),
                clock::get, 100);

        assertThat(limiter.tryConsume("chat", "same-key").allowed()).isTrue();
        assertThat(limiter.tryConsume("chat", "same-key").allowed()).isFalse();
        assertThat(limiter.tryConsume("auth", "same-key").allowed()).isTrue();
        assertThat(limiter.tryConsume("unknown", "same-key").allowed()).isTrue();
    }

    @Test
    void evictsStaleKeysWhenCapIsReached() {
        AtomicLong clock = new AtomicLong(0L);
        var limiter = new InMemoryRateLimiter(
                Map.of("auth", new InMemoryRateLimiter.Policy(5, Duration.ofSeconds(10))),
                clock::get, 2);

        limiter.tryConsume("auth", "ip-1");
        limiter.tryConsume("auth", "ip-2");
        assertThat(limiter.trackedKeys()).isEqualTo(2);

        // After 2 * window (20s), prior keys are stale and evicted on next request.
        clock.addAndGet(Duration.ofSeconds(21).toNanos());
        limiter.tryConsume("auth", "ip-3");
        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void validatesPolicyArguments() {
        assertThatThrownBy(() -> new InMemoryRateLimiter.Policy(0, Duration.ofSeconds(60)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InMemoryRateLimiter.Policy(10, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
