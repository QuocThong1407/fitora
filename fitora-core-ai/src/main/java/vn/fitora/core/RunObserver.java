package vn.fitora.core;

import java.util.UUID;

/** Low-cardinality observation boundary; implementations must not log message content. */
public interface RunObserver {
    void started(UUID run, UUID conversation);
    void finished(UUID run, UUID conversation, String outcome, String agent, String errorCode, long durationNanos);
    void busy();
}
