// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/cache/CacheConfiguration.java
package vn.fitora.infrastructure.cache;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import vn.fitora.fashion.catalog.ProductCatalogRepository;
import vn.fitora.infrastructure.fashion.PostgresProductCatalogRepository;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fitora.cache.enabled", havingValue = "true", matchIfMissing = true)
class CacheConfiguration {

    /**
     * Standalone member: no multicast, no TCP-IP join. Cluster join comes later.
     */
    static Config buildConfig(int catalogTtlSeconds) {
        Config config = new Config();
        config.setClusterName("fitora");
        config.setProperty("hazelcast.phone.home.enabled", "false");
        config.getNetworkConfig().getJoin().getMulticastConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getTcpIpConfig().setEnabled(false);
        config.getNetworkConfig().getJoin().getAutoDetectionConfig().setEnabled(false);
        config.getMapConfig(CachingProductCatalogRepository.MAP_NAME).setTimeToLiveSeconds(catalogTtlSeconds);
        return config;
    }

    @Bean(destroyMethod = "shutdown")
    HazelcastInstance hazelcastInstance(
            @Value("${fitora.cache.catalog-ttl-seconds:60}") int catalogTtlSeconds) {
        return Hazelcast.newHazelcastInstance(buildConfig(catalogTtlSeconds));
    }

    @Bean
    @Primary
    ProductCatalogRepository cachedProductCatalogRepository(
            HazelcastInstance hazelcast, PostgresProductCatalogRepository delegate) {
        return new CachingProductCatalogRepository(delegate,
                hazelcast.getMap(CachingProductCatalogRepository.MAP_NAME));
    }
}