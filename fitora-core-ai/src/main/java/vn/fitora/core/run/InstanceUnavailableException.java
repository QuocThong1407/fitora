package vn.fitora.core.run;

/** The instance no longer accepts agent runs. */
public final class InstanceUnavailableException extends RuntimeException {
    public InstanceUnavailableException() { super("Instance unavailable"); }
}
