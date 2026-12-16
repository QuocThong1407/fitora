package vn.fitora.core.execution;

/** Internal signal that no more work may be started for this run. */
public final class RunDeadlineExceededException extends RuntimeException {
    public RunDeadlineExceededException() { super("Run deadline exceeded"); }
}
