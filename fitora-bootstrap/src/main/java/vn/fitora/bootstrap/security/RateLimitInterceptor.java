package vn.fitora.bootstrap.security;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.core.execution.RateLimitDecision;
import vn.fitora.core.execution.RateLimiter;

/** Enforces per-user chat and per-IP auth rate limits before controller execution or SSE stream open. */
final class RateLimitInterceptor implements HandlerInterceptor {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final RateLimiter rateLimiter;
    private final MeterRegistry meters;

    RateLimitInterceptor(RateLimiter rateLimiter, MeterRegistry meters) {
        this.rateLimiter = rateLimiter;
        this.meters = meters;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (request.getDispatcherType() != DispatcherType.REQUEST) {
            return true;
        }
        if (!HttpMethod.POST.matches(request.getMethod())) {
            return true;
        }
        String path = request.getServletPath();
        String scope;
        String key;
        if ("/api/chat".equals(path) || "/api/chat/stream".equals(path) || "/api/chat/image".equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth == null || !auth.isAuthenticated() || auth.getName() == null || auth.getName().isBlank()) {
                return true;
            }
            scope = "chat";
            key = "user:" + auth.getName();
        } else if ("/api/auth/login".equals(path) || "/api/auth/register".equals(path)) {
            scope = "auth";
            String remote = request.getRemoteAddr();
            key = "ip:" + (remote == null || remote.isBlank() ? "unknown" : remote);
        } else {
            return true;
        }

        RateLimitDecision decision = rateLimiter.tryConsume(scope, key);
        if (decision.limit() > 0) {
            response.setHeader("X-RateLimit-Limit", Integer.toString(decision.limit()));
            response.setHeader("X-RateLimit-Remaining", Integer.toString(decision.remaining()));
        }
        if (decision.allowed()) {
            return true;
        }

        if (meters != null) {
            meters.counter("fitora.ratelimit.rejected", "scope", scope).increment();
        }
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("Retry-After", Long.toString(decision.retryAfterSeconds()));

        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase());
        problem.put("status", HttpStatus.TOO_MANY_REQUESTS.value());
        problem.put("detail", "Rate limit exceeded; please retry later.");
        problem.put("code", "RATE_LIMIT_EXCEEDED");
        problem.put("retryAfterSeconds", decision.retryAfterSeconds());
        response.getWriter().write(MAPPER.writeValueAsString(problem));
        return false;
    }
}
