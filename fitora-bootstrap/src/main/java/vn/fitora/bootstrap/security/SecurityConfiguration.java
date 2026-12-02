// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/security/SecurityConfiguration.java
package vn.fitora.bootstrap.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;

import vn.fitora.bootstrap.catalog.CatalogController;
import vn.fitora.bootstrap.profile.MeasurementsController;

@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
            @Value("${fitora.security.dev-user-header:false}") boolean devUserHeader) throws Exception {
        // JWT will replace the temporary X-User-Id header filter.
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.GET, CatalogController.PRODUCT_SEARCH_PATH).permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/chat").authenticated()
                        .requestMatchers(HttpMethod.PATCH, MeasurementsController.PATH).authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));
        if (devUserHeader) {
            http.addFilterBefore(new DevUserHeaderFilter(), AuthorizationFilter.class);
        }
        return http.build();
    }

    @Bean
    UserDetailsService userDetailsService() {
        // No default account or generated password in the foundation.
        return new InMemoryUserDetailsManager();
    }
}
