package vn.fitora.core.execution;

import java.time.Duration;
import java.util.Objects;

/** A provider failure that may be retried when the run policy permits it. */
public final class TransientProviderException extends RuntimeException {
    private final Duration retryAfter;

    public TransientProviderException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = Objects.requireNonNull(retryAfter);
        if (retryAfter.isNegative()) throw new IllegalArgumentException("Negative retry delay");
    }

    public Duration retryAfter() { return retryAfter; }
}
