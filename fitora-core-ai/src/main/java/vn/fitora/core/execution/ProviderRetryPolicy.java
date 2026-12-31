package vn.fitora.core.execution;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;
import java.util.function.Function;

/**
 * Retries a safe transient provider operation with bounded exponential backoff and jitter
 * within the remaining run deadline.
 */
public final class ProviderRetryPolicy {
    private static final Duration MINIMUM_RETRY_BUDGET = Duration.ofMillis(100);
    private static final int DEFAULT_MAX_ATTEMPTS = 2;
    private static final Duration DEFAULT_BASE_DELAY = Duration.ofMillis(250);
    private static final Duration DEFAULT_MAX_DELAY = Duration.ofSeconds(2);
    private static final double DEFAULT_JITTER_RATIO = 0.25;

    private final int maxAttempts;
    private final Duration baseDelay;
    private final Duration maxDelay;
    private final double jitterRatio;
    private final Sleeper sleeper;
    private final DoubleSupplier randomSource;

    public ProviderRetryPolicy() {
        this(DEFAULT_MAX_ATTEMPTS, DEFAULT_BASE_DELAY, DEFAULT_MAX_DELAY, DEFAULT_JITTER_RATIO);
    }

    public ProviderRetryPolicy(int maxAttempts, Duration baseDelay, Duration maxDelay, double jitterRatio) {
        this(maxAttempts, baseDelay, maxDelay, jitterRatio,
                duration -> Thread.sleep(duration.toMillis(), duration.toNanosPart() % 1_000_000),
                () -> ThreadLocalRandom.current().nextDouble());
    }

    ProviderRetryPolicy(Sleeper sleeper) {
        this(DEFAULT_MAX_ATTEMPTS, DEFAULT_BASE_DELAY, DEFAULT_MAX_DELAY, 0.0, sleeper, () -> 0.0);
    }

    ProviderRetryPolicy(int maxAttempts, Duration baseDelay, Duration maxDelay, double jitterRatio,
            Sleeper sleeper, DoubleSupplier randomSource) {
        if (maxAttempts < 1) throw new IllegalArgumentException("maxAttempts must be at least 1");
        Objects.requireNonNull(baseDelay, "baseDelay");
        Objects.requireNonNull(maxDelay, "maxDelay");
        if (baseDelay.isNegative()) throw new IllegalArgumentException("baseDelay must not be negative");
        if (maxDelay.compareTo(baseDelay) < 0) throw new IllegalArgumentException("maxDelay must be >= baseDelay");
        if (Double.isNaN(jitterRatio) || jitterRatio < 0.0 || jitterRatio > 1.0) {
            throw new IllegalArgumentException("jitterRatio must be between 0.0 and 1.0");
        }
        this.maxAttempts = maxAttempts;
        this.baseDelay = baseDelay;
        this.maxDelay = maxDelay;
        this.jitterRatio = jitterRatio;
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
        this.randomSource = Objects.requireNonNull(randomSource, "randomSource");
    }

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
                if (number >= maxAttempts) throw failure;
                Duration delay = computeDelay(number, failure.retryAfter());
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

    private Duration computeDelay(int failedAttempt, Duration retryAfter) {
        Duration backoff = exponentialBackoff(failedAttempt);
        if (jitterRatio > 0.0 && !backoff.isZero()) {
            double sample = Math.max(0.0, Math.min(1.0, randomSource.getAsDouble()));
            long jitterNanos = Math.round(backoff.toNanos() * jitterRatio * sample);
            backoff = backoff.plusNanos(jitterNanos);
            if (backoff.compareTo(maxDelay) > 0) {
                backoff = maxDelay;
            }
        }
        Duration serverHint = retryAfter == null || retryAfter.isNegative() ? Duration.ZERO : retryAfter;
        return serverHint.compareTo(backoff) > 0 ? serverHint : backoff;
    }

    private Duration exponentialBackoff(int failedAttempt) {
        if (baseDelay.isZero()) return Duration.ZERO;
        int shift = Math.min(failedAttempt - 1, 30);
        long multiplier = 1L << shift;
        long baseNanos = baseDelay.toNanos();
        long maxNanos = maxDelay.toNanos();
        if (baseNanos > maxNanos / multiplier) {
            return maxDelay;
        }
        return Duration.ofNanos(baseNanos * multiplier);
    }

    @FunctionalInterface interface Sleeper { void sleep(Duration duration) throws InterruptedException; }
}
