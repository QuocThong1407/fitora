// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/cache/CacheConfiguration.java
package vn.fitora.infrastructure.cache;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import java.util.Arrays;
import java.util.List;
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

    /** Standalone member: no multicast, no TCP-IP join. */
    static Config buildConfig(int catalogTtlSeconds) {
        return buildConfig(catalogTtlSeconds, List.of(), 5701);
    }

    /**
     * With members ("host:port"), joins them over TCP-IP. Without members, stays
     * standalone.
     */
    static Config buildConfig(int catalogTtlSeconds, List<String> members, int port) {
        Config config = new Config();
        config.setClusterName("fitora");
        config.setProperty("hazelcast.phone.home.enabled", "false");
        var join = config.getNetworkConfig().getJoin();
        join.getMulticastConfig().setEnabled(false);
        join.getAutoDetectionConfig().setEnabled(false);
        join.getTcpIpConfig().setEnabled(false);
        if (!members.isEmpty()) {
            config.getNetworkConfig().setPort(port).setPortAutoIncrement(false);
            join.getTcpIpConfig().setEnabled(true);
            members.forEach(join.getTcpIpConfig()::addMember);
        }
        config.getMapConfig(CachingProductCatalogRepository.MAP_NAME).setTimeToLiveSeconds(catalogTtlSeconds);
        return config;
    }

    static List<String> parseMembers(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Bean(destroyMethod = "shutdown")
    HazelcastInstance hazelcastInstance(
            @Value("${fitora.cache.catalog-ttl-seconds:60}") int catalogTtlSeconds,
            @Value("${fitora.cache.members:}") String members,
            @Value("${fitora.cache.port:5701}") int port,
            @Value("${fitora.cache.embedding-ttl-seconds:86400}") int embeddingTtlSeconds,
            @Value("${fitora.cache.embedding-max-entries:5000}") int embeddingMaxEntries) {
        Config config = buildConfig(catalogTtlSeconds, parseMembers(members), port);
        config.addMapConfig(EmbeddingCacheConfiguration.mapConfig(embeddingTtlSeconds, embeddingMaxEntries));
        return Hazelcast.newHazelcastInstance(config);
    }

    @Bean
    @Primary
    ProductCatalogRepository cachedProductCatalogRepository(
            HazelcastInstance hazelcast, PostgresProductCatalogRepository delegate) {
        return new CachingProductCatalogRepository(delegate,
                hazelcast.getMap(CachingProductCatalogRepository.MAP_NAME));
    }
}