// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/seed/ProductSeedLoaderIT.java
package vn.fitora.infrastructure.seed;

import java.util.Arrays;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.Product;
import vn.fitora.infrastructure.catalog.PostgresProductCatalogRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class ProductSeedLoaderIT {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    private static JdbcTemplate jdbc;
    private static ProductSeedLoader loader;
    private static CatalogSearch catalogSearch;

    @BeforeAll
    static void setUp() {
        DataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();

        EmbeddingClient fixed = text -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            float[] v = new float[EmbeddingClient.DIMENSIONS];
            Arrays.fill(v, 0.1f);
            return v;
        };
        jdbc = new JdbcTemplate(ds);
        catalogSearch = new CatalogSearch(new PostgresProductCatalogRepository(ds));
        loader = new ProductSeedLoader(jdbc, fixed,
                new TransactionTemplate(new DataSourceTransactionManager(ds)),
                "classpath*:seed-test/products-*.json");
    }

    @BeforeEach
    void clearProducts() {
        jdbc.update("DELETE FROM fashion.product_embeddings");
        jdbc.update("DELETE FROM fashion.products");
    }

    @Test
    void seedsProductsWithEmbeddingsAndIsIdempotent() throws Exception {
        jdbc.update("""
                INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                VALUES ('OLD-001', 'Existing product', 'shirt', 'shirt', 100, true)
                """);
        loader.run(null);

        assertThat(count("fashion.products")).isEqualTo(3);
        assertThat(count("fashion.product_embeddings")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT in_stock FROM fashion.products WHERE name = 'Áo thun cotton basic'", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT in_stock FROM fashion.products WHERE name = 'Đầm midi hoa nhí'", Boolean.class))
                .isFalse();
        assertThat(catalogSearch.search(new CatalogSearch.Query("t-shirt", null, 1)).items())
                .extracting(Product::name).containsExactly("Áo thun cotton basic");
        assertThat(catalogSearch.search(new CatalogSearch.Query("dress", null, 1)).items())
                .extracting(Product::inStock).containsExactly(false);
        assertThat(jdbc.queryForObject(
                "SELECT size_chart ->> 'unit' FROM fashion.products WHERE name = 'Áo thun cotton basic'",
                String.class)).isEqualTo("cm");
        assertThat(jdbc.queryForObject(
                "SELECT gender FROM fashion.products WHERE category = 'Đầm'", String.class))
                .isEqualTo("FEMALE");

        loader.run(null);

        assertThat(count("fashion.products")).isEqualTo(3);
        assertThat(count("fashion.product_embeddings")).isEqualTo(2);
    }

    @Test
    void refusesToGuessWhetherAnExistingProductMatchesASeed() {
        jdbc.update("""
                INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                VALUES ('EXISTING-001', 'Áo thun cotton basic', 'Áo thun', 't-shirt', 199000, true)
                """);

        assertThatThrownBy(() -> loader.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("resolve the product mapping");
        assertThat(count("fashion.products")).isEqualTo(1);
        assertThat(count("fashion.product_embeddings")).isZero();
    }

    private static int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
