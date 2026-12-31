package vn.fitora.core.execution;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProviderRetryPolicyTest {
    @Test void retriesOneTransientFailureAndPassesRemainingBudget() {
        AtomicLong clock = new AtomicLong();
        AtomicInteger calls = new AtomicInteger();
        var deadline = RunDeadline.after(Duration.ofSeconds(1), clock::get);
        var policy = new ProviderRetryPolicy(delay -> clock.addAndGet(delay.toNanos()));
        String result = policy.execute(deadline, remaining -> {
            if (calls.incrementAndGet() == 1) throw new TransientProviderException("unavailable", Duration.ofMillis(250));
            assertThat(remaining).isEqualTo(Duration.ofMillis(750));
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(calls).hasValue(2);
    }

    @Test void stopsAtTwoAttemptsAndDoesNotRetryPermanentErrors() {
        var deadline = RunDeadline.after(Duration.ofSeconds(1), () -> 0L);
        var policy = new ProviderRetryPolicy(delay -> { });
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> policy.execute(deadline, remaining -> {
            calls.incrementAndGet();
            throw new TransientProviderException("unavailable", Duration.ZERO);
        })).isInstanceOf(TransientProviderException.class);
        assertThat(calls).hasValue(2);
        calls.set(0);
        assertThatThrownBy(() -> policy.execute(deadline, remaining -> {
            calls.incrementAndGet();
            throw new IllegalArgumentException("invalid");
        })).isInstanceOf(IllegalArgumentException.class);
        assertThat(calls).hasValue(1);
    }

    @Test void doesNotRetryWhenDelayExceedsBudgetAndDiscardsLateSuccess() {
        AtomicLong clock = new AtomicLong();
        var deadline = RunDeadline.after(Duration.ofSeconds(1), clock::get);
        var policy = new ProviderRetryPolicy(delay -> clock.addAndGet(delay.toNanos()));
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> policy.execute(deadline, remaining -> {
            calls.incrementAndGet();
            throw new TransientProviderException("throttled", Duration.ofSeconds(1));
        })).isInstanceOf(TransientProviderException.class);
        assertThat(calls).hasValue(1);
        assertThatThrownBy(() -> policy.execute(deadline, remaining -> {
            clock.set(Duration.ofSeconds(1).toNanos());
            return "late";
        })).isInstanceOf(RunDeadlineExceededException.class);
    }

    @Test void interruptionStopsRetryAndPreservesInterruptFlag() {
        var policy = new ProviderRetryPolicy(delay -> { throw new InterruptedException(); });
        var deadline = RunDeadline.after(Duration.ofSeconds(1), () -> 0L);
        try {
            assertThatThrownBy(() -> policy.execute(deadline, remaining -> {
                throw new TransientProviderException("unavailable", Duration.ZERO);
            })).isInstanceOf(CancellationException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test void appliesExponentialBackoffCappedAtMaxDelayWithDeterministicJitter() {
        AtomicLong clock = new AtomicLong();
        List<Duration> slept = new ArrayList<>();
        var deadline = RunDeadline.after(Duration.ofSeconds(10), clock::get);
        var policy = new ProviderRetryPolicy(4, Duration.ofMillis(200), Duration.ofMillis(500), 0.25,
                delay -> {
                    slept.add(delay);
                    clock.addAndGet(delay.toNanos());
                },
                () -> 0.5);
        AtomicInteger calls = new AtomicInteger();
        String result = policy.execute(deadline, remaining -> {
            if (calls.incrementAndGet() < 4) {
                throw new TransientProviderException("unavailable", Duration.ZERO);
            }
            return "recovered";
        });
        assertThat(result).isEqualTo("recovered");
        assertThat(calls).hasValue(4);
        // Attempt 1: 200ms * (1 + 0.125) = 225ms
        // Attempt 2: 400ms * (1 + 0.125) = 450ms
        // Attempt 3: min(500ms, 800ms) = 500ms -> capped at maxDelay 500ms
        assertThat(slept).containsExactly(Duration.ofMillis(225), Duration.ofMillis(450), Duration.ofMillis(500));
    }

    @Test void respectsServerRetryAfterWhenLongerThanBackoff() {
        AtomicLong clock = new AtomicLong();
        List<Duration> slept = new ArrayList<>();
        var deadline = RunDeadline.after(Duration.ofSeconds(5), clock::get);
        var policy = new ProviderRetryPolicy(3, Duration.ofMillis(100), Duration.ofSeconds(1), 0.25,
                delay -> {
                    slept.add(delay);
                    clock.addAndGet(delay.toNanos());
                },
                () -> 0.0);
        AtomicInteger calls = new AtomicInteger();
        String result = policy.execute(deadline, remaining -> {
            if (calls.incrementAndGet() == 1) {
                throw new TransientProviderException("throttled", Duration.ofMillis(600));
            }
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(slept).containsExactly(Duration.ofMillis(600));
    }

    @Test void stopsRetryingMidSequenceWhenNextExponentialDelayExceedsRemainingBudget() {
        AtomicLong clock = new AtomicLong();
        List<Duration> slept = new ArrayList<>();
        // 650ms total budget: attempt 1 fails -> sleeps 200ms (450ms left);
        // attempt 2 fails -> next backoff 400ms leaves only 50ms < 100ms minimum budget -> abort without sleeping.
        var deadline = RunDeadline.after(Duration.ofMillis(650), clock::get);
        var policy = new ProviderRetryPolicy(4, Duration.ofMillis(200), Duration.ofSeconds(2), 0.0,
                delay -> {
                    slept.add(delay);
                    clock.addAndGet(delay.toNanos());
                },
                () -> 0.0);
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> policy.execute(deadline, remaining -> {
            calls.incrementAndGet();
            throw new TransientProviderException("unavailable", Duration.ZERO);
        })).isInstanceOf(TransientProviderException.class);
        assertThat(calls).hasValue(2);
        assertThat(slept).containsExactly(Duration.ofMillis(200));
    }

    @Test void rejectsInvalidBackoffConfiguration() {
        assertThatThrownBy(() -> new ProviderRetryPolicy(0, Duration.ofMillis(100), Duration.ofSeconds(1), 0.25))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProviderRetryPolicy(2, Duration.ofMillis(-1), Duration.ofSeconds(1), 0.25))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProviderRetryPolicy(2, Duration.ofSeconds(2), Duration.ofSeconds(1), 0.25))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProviderRetryPolicy(2, Duration.ofMillis(100), Duration.ofSeconds(1), 1.5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
