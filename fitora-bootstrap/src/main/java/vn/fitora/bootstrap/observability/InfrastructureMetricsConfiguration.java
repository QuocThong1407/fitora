package vn.fitora.bootstrap.observability;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.Locale;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.ProductCatalogRepository;
import vn.fitora.infrastructure.cache.CacheCounters;
import vn.fitora.infrastructure.cache.CachingEmbeddingClient;
import vn.fitora.infrastructure.cache.CachingProductCatalogRepository;

/**
 * Exports low-cardinality infrastructure cache and Resilience4j circuit breaker metrics to Micrometer.
 */
@Configuration(proxyBeanMethods = false)
public class InfrastructureMetricsConfiguration {

    @Bean
    MeterBinder infrastructureMeterBinder(
            ObjectProvider<EmbeddingClient> embeddingClients,
            ObjectProvider<ProductCatalogRepository> catalogRepositories,
            ObjectProvider<CircuitBreaker> circuitBreakers) {
        return registry -> {
            embeddingClients.orderedStream().forEach(client -> {
                if (client instanceof CachingEmbeddingClient cached) {
                    bindCache(registry, "embedding", cached.counters());
                }
            });
            catalogRepositories.orderedStream().forEach(repo -> {
                if (repo instanceof CachingProductCatalogRepository cached) {
                    bindCache(registry, "catalog", cached.counters());
                }
            });
            circuitBreakers.orderedStream().forEach(breaker -> bindCircuitBreaker(registry, breaker));
        };
    }

    static void bindCache(MeterRegistry registry, String cacheName, CacheCounters counters) {
        FunctionCounter.builder("fitora.cache.requests", counters, CacheCounters::hits)
                .tags("cache", cacheName, "result", "hit")
                .register(registry);
        FunctionCounter.builder("fitora.cache.requests", counters, CacheCounters::misses)
                .tags("cache", cacheName, "result", "miss")
                .register(registry);
        FunctionCounter.builder("fitora.cache.requests", counters, CacheCounters::errors)
                .tags("cache", cacheName, "result", "error")
                .register(registry);
        Gauge.builder("fitora.cache.hit.rate", counters, CacheCounters::hitRate)
                .tags("cache", cacheName)
                .register(registry);
    }

    static void bindCircuitBreaker(MeterRegistry registry, CircuitBreaker breaker) {
        String name = breaker.getName();
        for (CircuitBreaker.State state : CircuitBreaker.State.values()) {
            Gauge.builder("resilience4j.circuitbreaker.state", breaker,
                            b -> b.getState() == state ? 1.0 : 0.0)
                    .tags("name", name, "state", state.name().toLowerCase(Locale.ROOT))
                    .register(registry);
        }
        Gauge.builder("resilience4j.circuitbreaker.failure.rate", breaker,
                        b -> b.getMetrics().getFailureRate())
                .tags("name", name)
                .register(registry);
        Gauge.builder("resilience4j.circuitbreaker.buffered.calls", breaker,
                        b -> b.getMetrics().getNumberOfSuccessfulCalls())
                .tags("name", name, "kind", "successful")
                .register(registry);
        Gauge.builder("resilience4j.circuitbreaker.buffered.calls", breaker,
                        b -> b.getMetrics().getNumberOfFailedCalls())
                .tags("name", name, "kind", "failed")
                .register(registry);

        Counter notPermitted = Counter.builder("resilience4j.circuitbreaker.not.permitted.calls")
                .tags("name", name)
                .register(registry);
        Counter successful = Counter.builder("resilience4j.circuitbreaker.calls")
                .tags("name", name, "kind", "successful")
                .register(registry);
        Counter failed = Counter.builder("resilience4j.circuitbreaker.calls")
                .tags("name", name, "kind", "failed")
                .register(registry);
        Counter ignored = Counter.builder("resilience4j.circuitbreaker.calls")
                .tags("name", name, "kind", "ignored")
                .register(registry);

        breaker.getEventPublisher()
                .onCallNotPermitted(event -> notPermitted.increment())
                .onSuccess(event -> successful.increment())
                .onError(event -> failed.increment())
                .onIgnoredError(event -> ignored.increment());
    }
}
