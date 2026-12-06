// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/cache/CachingProductCatalogRepositoryTest.java
package vn.fitora.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.Product;

class CachingProductCatalogRepositoryTest {
    private static final List<Product> PRODUCTS = List.of(new Product("A1", "Ao thun", "shirt", 199000, true));
    private static final CatalogSearch.Query QUERY = new CatalogSearch.Query("shirt", 300000, 1);

    private final AtomicInteger databaseCalls = new AtomicInteger();
    private HazelcastInstance hazelcast;
    private CachingProductCatalogRepository repository;

    @BeforeEach
    void setUp() {
        hazelcast = Hazelcast.newHazelcastInstance(CacheConfiguration.buildConfig(60));
        repository = new CachingProductCatalogRepository(
                (query, offset, limit) -> {
                    databaseCalls.incrementAndGet();
                    return PRODUCTS;
                },
                hazelcast.getMap(CachingProductCatalogRepository.MAP_NAME));
    }

    @AfterEach
    void tearDown() {
        if (hazelcast.getLifecycleService().isRunning()) {
            hazelcast.shutdown();
        }
    }

    @Test
    void sameQueryIsServedFromCacheTheSecondTime() {
        assertThat(repository.find(QUERY, 0, 21)).isEqualTo(PRODUCTS);
        assertThat(repository.find(QUERY, 0, 21)).isEqualTo(PRODUCTS);

        assertThat(databaseCalls.get()).isEqualTo(1);
        assertThat(repository.counters().hits()).isEqualTo(1);
        assertThat(repository.counters().misses()).isEqualTo(1);
    }

    @Test
    void differentOffsetIsADifferentCacheEntry() {
        repository.find(QUERY, 0, 21);
        repository.find(QUERY, 20, 21);

        assertThat(databaseCalls.get()).isEqualTo(2);
    }

    @Test
    void fallsBackToDatabaseWhenHazelcastIsDown() {
        hazelcast.shutdown();

        assertThat(repository.find(QUERY, 0, 21)).isEqualTo(PRODUCTS);
        assertThat(repository.find(QUERY, 0, 21)).isEqualTo(PRODUCTS);

        assertThat(databaseCalls.get()).isEqualTo(2);
        assertThat(repository.counters().errors()).isPositive();
    }
}