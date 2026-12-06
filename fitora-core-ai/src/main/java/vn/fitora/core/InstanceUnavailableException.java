package vn.fitora.core;

/** The instance no longer accepts agent runs. */
public final class InstanceUnavailableException extends RuntimeException {
    public InstanceUnavailableException() { super("Instance unavailable"); }
}
