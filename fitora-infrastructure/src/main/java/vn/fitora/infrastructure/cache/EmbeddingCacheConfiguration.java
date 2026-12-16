// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/cache/EmbeddingCacheConfiguration.java
package vn.fitora.infrastructure.cache;

import com.hazelcast.config.EvictionConfig;
import com.hazelcast.config.EvictionPolicy;
import com.hazelcast.config.MapConfig;
import com.hazelcast.config.MaxSizePolicy;
import com.hazelcast.core.HazelcastInstance;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import vn.fitora.core.provider.EmbeddingClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fitora.cache.enabled", havingValue = "true", matchIfMissing = true)
class EmbeddingCacheConfiguration {

    static MapConfig mapConfig(int ttlSeconds, int maxEntries) {
        return new MapConfig(CachingEmbeddingClient.MAP_NAME)
                .setTimeToLiveSeconds(ttlSeconds)
                .setEvictionConfig(new EvictionConfig()
                        .setEvictionPolicy(EvictionPolicy.LRU)
                        .setMaxSizePolicy(MaxSizePolicy.PER_NODE)
                        .setSize(maxEntries));
    }

    @Bean
    @Primary
    EmbeddingClient cachedEmbeddingClient(
            HazelcastInstance hazelcast,
            @Qualifier("embeddingClient") EmbeddingClient delegate,
            @Value("${fitora.llm.provider:mock}") String provider,
            @Value("${fitora.llm.gemini.embedding-model:none}") String model) {
        return new CachingEmbeddingClient(delegate, hazelcast.getMap(CachingEmbeddingClient.MAP_NAME),
                provider + ":" + model);
    }
}