// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/catalog/InfrastructureCatalogConfiguration.java
package vn.fitora.infrastructure.catalog;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.fashion.catalog.ProductRetriever;

@Configuration(proxyBeanMethods = false)
class InfrastructureCatalogConfiguration {
    @Bean
    ProductRetriever productRetriever(JdbcTemplate jdbc) {
        return new JdbcProductRetriever(jdbc);
    }
}