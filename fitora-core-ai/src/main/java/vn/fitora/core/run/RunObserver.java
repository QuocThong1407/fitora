package vn.fitora.core.run;

import java.util.UUID;
import java.util.function.IntSupplier;

/** Low-cardinality observation boundary; implementations must not log message content. */
public interface RunObserver {
    void started(UUID run, UUID conversation);
    void finished(UUID run, UUID conversation, String outcome, String agent, String errorCode, long durationNanos);
    void busy();
    default void overloaded() { }
    default void admissionMetrics(int capacity, IntSupplier occupied, IntSupplier lingering) { }
    default void streamFirstEvent(UUID run, long latencyNanos) { }
    default void streamFirstContent(UUID run, long latencyNanos) { }
    default void streamDisconnected(UUID run) { }
}
