// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/catalog/InfrastructureCatalogConfiguration.java
package vn.fitora.infrastructure.catalog;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.fit.MeasurementProvider;
import vn.fitora.fashion.fit.MeasurementUpdater;
import vn.fitora.fashion.fit.SizeChartProvider;
import vn.fitora.fashion.profile.ProfileUpdater;
import vn.fitora.infrastructure.fit.JdbcMeasurementProvider;
import vn.fitora.infrastructure.fit.JdbcMeasurementUpdater;
import vn.fitora.infrastructure.fit.JdbcSizeChartProvider;
import vn.fitora.infrastructure.profile.JdbcProfileUpdater;

@Configuration(proxyBeanMethods = false)
class InfrastructureCatalogConfiguration {
    @Bean
    @Primary
    ProductRetriever productRetriever(JdbcTemplate jdbc) {
        return new JdbcProductRetriever(jdbc);
    }

    @Bean
    ProductRetriever visualProductRetriever(JdbcTemplate jdbc) {
        return new JdbcProductRetriever(jdbc, JdbcProductRetriever.MULTIMODAL_TABLE);
    }

    @Bean
    MeasurementProvider measurementProvider(JdbcTemplate jdbc) {
        return new JdbcMeasurementProvider(jdbc);
    }

    @Bean
    MeasurementUpdater measurementUpdater(JdbcTemplate jdbc) {
        return new JdbcMeasurementUpdater(jdbc);
    }

    @Bean
    ProfileUpdater profileUpdater(JdbcTemplate jdbc) {
        return new JdbcProfileUpdater(jdbc);
    }

    @Bean
    SizeChartProvider sizeChartProvider(JdbcTemplate jdbc) {
        return new JdbcSizeChartProvider(jdbc, JsonMapper.builder().build());
    }
}