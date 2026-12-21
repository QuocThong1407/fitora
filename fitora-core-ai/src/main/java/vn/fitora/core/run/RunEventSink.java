package vn.fitora.core.run;

/** Sink receiving ordered events from an admitted streaming run. */
@FunctionalInterface
public interface RunEventSink {
    void emit(RunEvent event);

    default boolean isConnected() {
        return true;
    }
}
