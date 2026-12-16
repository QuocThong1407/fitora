package vn.fitora.core.execution;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/** A monotonic deadline shared by the work belonging to one admitted run. */
public final class RunDeadline {
    private final long endNanos;
    private final LongSupplier ticker;

    private RunDeadline(Duration duration, LongSupplier ticker) {
        Objects.requireNonNull(duration);
        this.ticker = Objects.requireNonNull(ticker);
        if (duration.isZero() || duration.isNegative()) throw new IllegalArgumentException("Deadline must be positive");
        this.endNanos = ticker.getAsLong() + duration.toNanos();
    }

    public static RunDeadline after(Duration duration) {
        return new RunDeadline(duration, System::nanoTime);
    }

    static RunDeadline after(Duration duration, LongSupplier ticker) {
        return new RunDeadline(duration, ticker);
    }

    public Duration remaining() {
        long nanos = endNanos - ticker.getAsLong();
        return nanos <= 0 ? Duration.ZERO : Duration.ofNanos(nanos);
    }

    public boolean expired() {
        return remaining().isZero();
    }
}
