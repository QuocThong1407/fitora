// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/seed/ProductSeedLoaderIT.java
package vn.fitora.infrastructure.seed;

import java.util.Arrays;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.EmbeddingClient;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class ProductSeedLoaderIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcTemplate jdbc;
    private static ProductSeedLoader loader;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();

        EmbeddingClient fixed = text -> {
            float[] v = new float[EmbeddingClient.DIMENSIONS];
            Arrays.fill(v, 0.1f);
            return v;
        };
        jdbc = new JdbcTemplate(ds);
        loader = new ProductSeedLoader(jdbc, fixed,
                new TransactionTemplate(new DataSourceTransactionManager(ds)),
                "classpath*:seed-test/products-*.json");
    }

    @Test
    void seedsProductsWithEmbeddingsAndIsIdempotent() throws Exception {
        loader.run(null);

        assertThat(count("fashion.products")).isEqualTo(2);
        assertThat(count("fashion.product_embeddings")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT size_chart ->> 'unit' FROM fashion.products WHERE name = 'Áo thun cotton basic'",
                String.class)).isEqualTo("cm");
        assertThat(jdbc.queryForObject(
                "SELECT gender FROM fashion.products WHERE category = 'Đầm'", String.class))
                .isEqualTo("FEMALE");

        loader.run(null);

        assertThat(count("fashion.products")).isEqualTo(2);
    }

    private static int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}