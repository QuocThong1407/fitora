// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/security/SecurityConfiguration.java
package vn.fitora.bootstrap.security;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import vn.fitora.bootstrap.catalog.CatalogController;
import vn.fitora.bootstrap.profile.MeasurementsController;
import vn.fitora.bootstrap.profile.ProfileController;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {
    private final AtomicInteger managementPort = new AtomicInteger(-1);

    @EventListener(WebServerInitializedEvent.class)
    void onWebServerInitialized(WebServerInitializedEvent event) {
        if ("management".equals(event.getApplicationContext().getServerNamespace())) {
            managementPort.set(event.getWebServer().getPort());
        }
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder decoder,
            @Value("${springdoc.swagger-ui.enabled:false}") boolean swaggerEnabled) throws Exception {
        RequestMatcher managementPrometheus = request -> {
            int port = managementPort.get();
            return port > 0
                    && request.getLocalPort() == port
                    && HttpMethod.GET.matches(request.getMethod())
                    && "/actuator/prometheus".equals(request.getRequestURI());
        };
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> {
                    requests
                            .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                            .requestMatchers(managementPrometheus).permitAll()
                            .requestMatchers(HttpMethod.GET, CatalogController.PRODUCT_SEARCH_PATH).permitAll();
                    if (swaggerEnabled) {
                        requests.requestMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**",
                                "/openapi/fitora.yaml", "/v3/api-docs/swagger-config").permitAll();
                    }
                    requests
                            .requestMatchers(HttpMethod.GET, "/api/conversations", "/api/conversations/*/messages")
                            .authenticated()
                            .requestMatchers(HttpMethod.GET, "/api/runs/*", "/api/runs/by-request/*").authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                    "/api/auth/refresh", "/api/auth/logout")
                            .permitAll()
                            .requestMatchers(HttpMethod.POST, "/api/chat").authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/chat/stream").authenticated()
                            .requestMatchers(HttpMethod.POST, "/api/chat/image").authenticated()
                            .requestMatchers(HttpMethod.PATCH, MeasurementsController.PATH).authenticated()
                            .requestMatchers(HttpMethod.PATCH, ProfileController.PATH).authenticated()
                            .anyRequest().denyAll();
                })
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(decoder)));
        return http.build();
    }

    @Bean
    UserDetailsService userDetailsService() {
        // No default account or generated password in the foundation.
        return new InMemoryUserDetailsManager();
    }
}