package vn.fitora.bootstrap.security;

public final class AuthFailure extends RuntimeException {
    public enum Reason { INVALID_REQUEST, EMAIL_IN_USE, INVALID_CREDENTIALS, INVALID_REFRESH }
    private final Reason reason;
    public AuthFailure(Reason reason) { super(reason.name()); this.reason = reason; }
    public Reason reason() { return reason; }
}
