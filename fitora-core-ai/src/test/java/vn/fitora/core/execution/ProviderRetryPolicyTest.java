package vn.fitora.core.execution;

import java.time.Duration;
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
}
