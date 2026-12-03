package vn.fitora.core;

/** Admission rejected before a run was created. */
public final class RunOverloadedException extends RuntimeException {
    public RunOverloadedException() { super("Run capacity is exhausted"); }
}
