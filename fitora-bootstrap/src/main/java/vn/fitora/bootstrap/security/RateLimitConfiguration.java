package vn.fitora.bootstrap.security;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import vn.fitora.core.execution.InMemoryRateLimiter;
import vn.fitora.core.execution.RateLimiter;

@Configuration(proxyBeanMethods = false)
class RateLimitConfiguration {
    @Bean
    @ConditionalOnMissingBean
    RateLimiter rateLimiter(
            @Value("${fitora.rate-limit.enabled:true}") boolean enabled,
            @Value("${fitora.rate-limit.chat.requests-per-minute:20}") int chatLimit,
            @Value("${fitora.rate-limit.chat.window:60s}") Duration chatWindow,
            @Value("${fitora.rate-limit.auth.requests-per-minute:30}") int authLimit,
            @Value("${fitora.rate-limit.auth.window:60s}") Duration authWindow) {
        if (!enabled) {
            return RateLimiter.ALLOW_ALL;
        }
        return new InMemoryRateLimiter(Map.of(
                "chat", new InMemoryRateLimiter.Policy(chatLimit, chatWindow),
                "auth", new InMemoryRateLimiter.Policy(authLimit, authWindow)));
    }

    @Bean
    WebMvcConfigurer rateLimitWebMvcConfigurer(RateLimiter rateLimiter, ObjectProvider<MeterRegistry> meters) {
        RateLimitInterceptor interceptor = new RateLimitInterceptor(rateLimiter, meters.getIfAvailable());
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(interceptor)
                        .addPathPatterns("/api/chat", "/api/chat/stream", "/api/chat/image",
                                "/api/auth/login", "/api/auth/register");
            }
        };
    }
}
