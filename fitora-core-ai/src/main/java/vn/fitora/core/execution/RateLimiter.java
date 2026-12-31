package vn.fitora.core.execution;

/** Rate-limiting port evaluated by caller scope (e.g., chat per user, auth per IP). */
@FunctionalInterface
public interface RateLimiter {
    RateLimiter ALLOW_ALL = (scope, key) -> RateLimitDecision.unlimited();

    RateLimitDecision tryConsume(String scope, String key);
}
