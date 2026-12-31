package vn.fitora.core.execution;

/** Result of evaluating a rate-limit token consumption request. */
public record RateLimitDecision(boolean allowed, int limit, int remaining, long retryAfterSeconds) {
    public static RateLimitDecision unlimited() {
        return new RateLimitDecision(true, 0, 0, 0L);
    }
}
