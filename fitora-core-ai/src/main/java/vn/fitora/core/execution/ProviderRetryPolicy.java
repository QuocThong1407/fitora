package vn.fitora.core.execution;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.Function;

/** Retries a safe provider operation at most once within the run deadline. */
public final class ProviderRetryPolicy {
    private static final Duration MINIMUM_RETRY_BUDGET = Duration.ofMillis(100);
    private final Sleeper sleeper;

    public ProviderRetryPolicy() {
        this(duration -> Thread.sleep(duration.toMillis(), duration.toNanosPart() % 1_000_000));
    }

    ProviderRetryPolicy(Sleeper sleeper) { this.sleeper = Objects.requireNonNull(sleeper); }

    public <T> T execute(RunDeadline deadline, Function<Duration, T> attempt) {
        Objects.requireNonNull(deadline);
        Objects.requireNonNull(attempt);
        for (int number = 1; ; number++) {
            Duration remaining = deadline.remaining();
            if (remaining.isZero()) throw new RunDeadlineExceededException();
            if (Thread.currentThread().isInterrupted()) throw new CancellationException("Provider call interrupted");
            try {
                T result = attempt.apply(remaining);
                if (deadline.expired()) throw new RunDeadlineExceededException();
                return result;
            } catch (TransientProviderException failure) {
                if (number == 2) throw failure;
                Duration delay = failure.retryAfter();
                Duration available = deadline.remaining();
                if (available.compareTo(MINIMUM_RETRY_BUDGET) <= 0
                        || available.minus(MINIMUM_RETRY_BUDGET).compareTo(delay) < 0) throw failure;
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new CancellationException("Provider retry interrupted");
                }
            }
        }
    }

    @FunctionalInterface interface Sleeper { void sleep(Duration duration) throws InterruptedException; }
}
