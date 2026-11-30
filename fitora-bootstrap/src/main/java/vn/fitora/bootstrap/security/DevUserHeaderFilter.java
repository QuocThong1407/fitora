// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/security/DevUserHeaderFilter.java
package vn.fitora.bootstrap.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Temporary dev-only authentication from X-User-Id. Not a Spring bean; enabled
 * by SecurityConfiguration.
 */
final class DevUserHeaderFilter extends OncePerRequestFilter {
    static final String HEADER = "X-User-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        String value = request.getHeader(HEADER);
        if (value != null) {
            try {
                UUID userId = UUID.fromString(value.trim());
                SecurityContextHolder.getContext().setAuthentication(
                        UsernamePasswordAuthenticationToken.authenticated(
                                userId.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
            } catch (IllegalArgumentException ignored) {
                // invalid header => stays anonymous => 401
            }
        }
        chain.doFilter(request, response);
    }
}