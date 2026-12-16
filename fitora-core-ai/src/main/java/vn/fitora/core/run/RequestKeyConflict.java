package vn.fitora.core.run;

/** Signals an atomic idempotency-key collision; details are looked up after rollback. */
public final class RequestKeyConflict extends RuntimeException { }
