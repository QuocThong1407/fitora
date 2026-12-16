// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/seed/SeedConfiguration.java
package vn.fitora.infrastructure.seed;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import vn.fitora.core.provider.EmbeddingClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "fitora.seed.enabled", havingValue = "true")
class SeedConfiguration {

    @Bean
    ProductSeedLoader productSeedLoader(JdbcTemplate jdbc, EmbeddingClient embeddings, TransactionTemplate tx) {
        return new ProductSeedLoader(jdbc, embeddings, tx);
    }
}