// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/cache/CacheWiringTest.java
package vn.fitora.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.hazelcast.core.HazelcastInstance;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.ProductCatalogRepository;
import vn.fitora.infrastructure.catalog.PostgresProductCatalogRepository;

class CacheWiringTest {

    @Configuration(proxyBeanMethods = false)
    static class Delegates {
        @Bean
        AtomicInteger embeddingCalls() {
            return new AtomicInteger();
        }

        @Bean
        EmbeddingClient embeddingClient(AtomicInteger embeddingCalls) {
            return text -> {
                embeddingCalls.incrementAndGet();
                return new float[EmbeddingClient.DIMENSIONS];
            };
        }

        @Bean
        PostgresProductCatalogRepository postgresProductCatalogRepository() {
            return new PostgresProductCatalogRepository(mock(DataSource.class));
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CacheConfiguration.class, EmbeddingCacheConfiguration.class, Delegates.class);

    @Test
    void cachingBeansAreUsedByDefault() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(EmbeddingClient.class)).isInstanceOf(CachingEmbeddingClient.class);
            assertThat(context.getBean(ProductCatalogRepository.class))
                    .isInstanceOf(CachingProductCatalogRepository.class);
        });
    }

    @Test
    void embeddingCallGoesThroughCache() {
        runner.run(context -> {
            EmbeddingClient client = context.getBean(EmbeddingClient.class);
            client.embed("ao thun trang");
            client.embed("ao thun trang");

            assertThat(context.getBean(AtomicInteger.class).get()).isEqualTo(1);
        });
    }

    @Test
    void cacheCanBeDisabled() {
        runner.withPropertyValues("fitora.cache.enabled=false").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(HazelcastInstance.class);
            assertThat(context.getBean(EmbeddingClient.class)).isNotInstanceOf(CachingEmbeddingClient.class);
        });
    }
}