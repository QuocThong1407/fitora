package vn.fitora.bootstrap.observability;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import vn.fitora.core.provider.LlmUsage;
import vn.fitora.infrastructure.cache.CacheCounters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class LlmUsageMonitoringTest {

    @Test
    void recordsGeminiTokensAndEstimatesUsdCostSeparatingCachedInputAndThoughts() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        LlmUsageMonitoring monitoring = new LlmUsageMonitoring(registry, 0.10, 0.40, 0.025);

        monitoring.record(new LlmUsage("gemini", "gemini-3.5-flash-lite", "chat",
                1_000_000L, 500_000L, 500_000L, 400_000L, 2_000_000L));

        // non-cached input: 600k * $0.10/M = $0.06
        // cached input:     400k * $0.025/M = $0.01
        // output + thought: 1M * $0.40/M = $0.40
        // total expected:   $0.47
        assertThat(registry.counter("fitora.llm.calls",
                "provider", "gemini", "model", "gemini-3.5-flash-lite", "operation", "chat").count())
                .isEqualTo(1.0);
        assertThat(registry.counter("fitora.llm.tokens",
                "provider", "gemini", "model", "gemini-3.5-flash-lite", "operation", "chat", "type", "input").count())
                .isEqualTo(1_000_000.0);
        assertThat(registry.counter("fitora.llm.tokens",
                "provider", "gemini", "model", "gemini-3.5-flash-lite", "operation", "chat", "type", "output").count())
                .isEqualTo(500_000.0);
        assertThat(registry.counter("fitora.llm.tokens",
                "provider", "gemini", "model", "gemini-3.5-flash-lite", "operation", "chat", "type", "thought").count())
                .isEqualTo(500_000.0);
        assertThat(registry.counter("fitora.llm.tokens",
                "provider", "gemini", "model", "gemini-3.5-flash-lite", "operation", "chat", "type", "cached_input").count())
                .isEqualTo(400_000.0);
        assertThat(registry.counter("fitora.llm.estimated.cost.usd",
                "provider", "gemini", "model", "gemini-3.5-flash-lite", "operation", "chat").count())
                .isCloseTo(0.47, within(1e-9));
    }

    @Test
    void mockProviderReportsTokensWithZeroEstimatedCost() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        LlmUsageMonitoring monitoring = new LlmUsageMonitoring(registry, 0.10, 0.40, 0.025);

        monitoring.record(new LlmUsage("mock", "mock", "chat", 100L, 50L, 0L, 0L, 150L));

        assertThat(registry.counter("fitora.llm.calls",
                "provider", "mock", "model", "mock", "operation", "chat").count()).isEqualTo(1.0);
        assertThat(registry.counter("fitora.llm.tokens",
                "provider", "mock", "model", "mock", "operation", "chat", "type", "input").count()).isEqualTo(100.0);
        assertThat(registry.counter("fitora.llm.estimated.cost.usd",
                "provider", "mock", "model", "mock", "operation", "chat").count()).isEqualTo(0.0);
    }

    @Test
    void bindsCacheCountersAndCircuitBreakerStateAndEvents() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        CacheCounters counters = new CacheCounters();
        InfrastructureMetricsConfiguration.bindCache(registry, "catalog", counters);
        assertThat(registry.get("fitora.cache.requests").tags("cache", "catalog", "result", "hit").functionCounter().count())
                .isEqualTo(0.0);
        assertThat(registry.get("fitora.cache.hit.rate").tags("cache", "catalog").gauge().value())
                .isEqualTo(0.0);

        CircuitBreaker breaker = CircuitBreaker.of("gemini", CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .build());
        InfrastructureMetricsConfiguration.bindCircuitBreaker(registry, breaker);

        assertThat(registry.get("resilience4j.circuitbreaker.state")
                .tags("name", "gemini", "state", "closed").gauge().value()).isEqualTo(1.0);
        assertThat(registry.get("resilience4j.circuitbreaker.state")
                .tags("name", "gemini", "state", "open").gauge().value()).isEqualTo(0.0);

        breaker.onError(1L, java.util.concurrent.TimeUnit.MILLISECONDS, new RuntimeException("boom"));
        breaker.onError(1L, java.util.concurrent.TimeUnit.MILLISECONDS, new RuntimeException("boom"));

        assertThat(registry.get("resilience4j.circuitbreaker.state")
                .tags("name", "gemini", "state", "open").gauge().value()).isEqualTo(1.0);
        assertThat(registry.counter("resilience4j.circuitbreaker.calls",
                "name", "gemini", "kind", "failed").count()).isEqualTo(2.0);
    }
}
