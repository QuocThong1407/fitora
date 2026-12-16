package vn.fitora.integration;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.List;

import javax.sql.DataSource;

import com.jayway.jsonpath.JsonPath;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class FoundationIT {
    private static final String CATALOG = "/api/catalog/products";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Flyway flyway;

    @Test
    void migratesBothModuleSchemasAndCanMigrateAgainSafely() {
        assertThat(jdbc.queryForList(
                "select schema_name from information_schema.schemata where schema_name in ('agent', 'fashion')",
                String.class)).containsExactlyInAnyOrder("agent", "fashion");
        assertThat(flyway.info().applied())
                .extracting(migration -> migration.getVersion().getVersion())
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14");
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }

    @Test
    void upgradesV5AndPreservesBothProductSetsAndEmbeddings() throws Exception {
        String databaseName = "catalog_upgrade";
        jdbc.execute("CREATE DATABASE " + databaseName);
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + databaseName);
        Flyway baseline = Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .target("5")
                .load();
        assertThat(baseline.migrate().migrationsExecuted).isEqualTo(5);

        try (Connection connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO fashion.products (id, name, category, price)
                    VALUES ('11111111-1111-1111-1111-111111111111', 'Existing', 'Áo sơ mi', 100)
                    """);
            statement.executeUpdate("""
                    INSERT INTO fashion.product_embeddings (product_id, embedding)
                    VALUES ('11111111-1111-1111-1111-111111111111', array_fill(0.1::real, ARRAY[768])::vector)
                    """);
            statement.executeUpdate("""
                    INSERT INTO fashion.product (code, name, product_type, price_vnd, in_stock)
                    VALUES ('OLD-001', 'Legacy', 'shirt', 300000, false)
                    """);
        }

        Flyway upgraded = Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .load();
        assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(9);
        assertThat(upgraded.validateWithResult().validationSuccessful).isTrue();
        try (Connection connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.createStatement()) {
            try (var products = statement.executeQuery("SELECT count(*) FROM fashion.products")) {
                assertThat(products.next()).isTrue();
                assertThat(products.getInt(1)).isEqualTo(2);
            }
            try (var legacy = statement.executeQuery(
                    "SELECT price, in_stock, product_type FROM fashion.products WHERE code = 'OLD-001'")) {
                assertThat(legacy.next()).isTrue();
                assertThat(legacy.getInt("price")).isEqualTo(300000);
                assertThat(legacy.getBoolean("in_stock")).isFalse();
                assertThat(legacy.getString("product_type")).isEqualTo("shirt");
            }
            try (var embedding = statement.executeQuery(
                    "SELECT count(*) FROM fashion.product_embeddings WHERE product_id = '11111111-1111-1111-1111-111111111111'")) {
                assertThat(embedding.next()).isTrue();
                assertThat(embedding.getInt(1)).isEqualTo(1);
            }
            try (var oldTable = statement.executeQuery("SELECT to_regclass('fashion.product')")) {
                assertThat(oldTable.next()).isTrue();
                assertThat(oldTable.getString(1)).isNull();
            }
        }
    }

    @Test
    void upgradeRollsBackWhenLegacyCodesConflict() throws Exception {
        String databaseName = "catalog_conflict";
        jdbc.execute("CREATE DATABASE " + databaseName);
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + databaseName);
        Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).target("5")
                .load().migrate();
        try (Connection connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO fashion.products (id, name, category, price)
                    VALUES ('11111111-1111-1111-1111-111111111111', 'Existing', 'shirt', 100)
                    """);
            statement.executeUpdate("""
                    INSERT INTO fashion.product (code, name, product_type, price_vnd, in_stock)
                    VALUES ('P-11111111111111111111111111111111', 'Legacy', 'shirt', 100, true)
                    """);
        }
        Flyway upgraded = Flyway.configure().dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword()).load();
        assertThatThrownBy(upgraded::migrate).isInstanceOf(org.flywaydb.core.api.FlywayException.class);
        try (Connection connection = DriverManager.getConnection(url, POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement();
             var result = statement.executeQuery("""
                     SELECT (SELECT count(*) FROM fashion.products),
                            (SELECT count(*) FROM fashion.product),
                            (SELECT count(*) FROM information_schema.columns
                             WHERE table_schema = 'fashion' AND table_name = 'products' AND column_name = 'code')
                     """)) {
            assertThat(result.next()).isTrue();
            assertThat(result.getInt(1)).isEqualTo(1);
            assertThat(result.getInt(2)).isEqualTo(1);
            assertThat(result.getInt(3)).isZero();
        }
    }

    @Test
    void applicationServesPublicHealthWithoutDetails() throws Exception {
        HttpResponse<String> response = get("/actuator/health");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"").doesNotContain("components");
        assertThat(get("/actuator/health/readiness").statusCode()).isEqualTo(200);
    }

    @Test
    void managementAndApplicationEndpointsAreNotPublic() throws Exception {
        assertThat(get("/actuator/env").statusCode()).isEqualTo(401);
        assertThat(get("/api/v1/agents").statusCode()).isEqualTo(401);
    }

    @Test
    void chatRequiresAuthenticationWithTheDevHeaderDisabled() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat"))
                    .header("Content-Type", "application/json")
                    .header("X-User-Id", "11111111-1111-1111-1111-111111111111")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"hello\"}"))
                    .timeout(Duration.ofSeconds(15)).build();
            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        }
    }

    @Test
    @Sql("/demo/catalog-products.sql")
    void publicCatalogFiltersAndPagesTheCompleteOrdering() throws Exception {
        String query = CATALOG + "?type=shirt&maxPrice=300000";
        HttpResponse<String> first = get(query);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(codes(first)).hasSize(20).doesNotHaveDuplicates()
                .startsWith("SHIRT-001", "SHIRT-002").endsWith("SHIRT-020");
        assertThat(JsonPath.<List<String>>read(first.body(), "$.items[*].availability"))
                .containsOnly("IN_STOCK");
        assertThat(JsonPath.<Integer>read(first.body(), "$.items[19].priceVnd")).isEqualTo(300000);
        assertThat(JsonPath.<Integer>read(first.body(), "$.nextPage")).isEqualTo(2);

        HttpResponse<String> second = get(query + "&page=2");
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(codes(second)).containsExactly("SHIRT-021", "SHIRT-022");
        assertThat(JsonPath.<List<String>>read(second.body(), "$.items[*].availability"))
                .containsOnly("OUT_OF_STOCK");
        assertThat(JsonPath.<Integer>read(second.body(), "$.nextPage")).isNull();
    }

    @Test
    @Sql("/demo/catalog-products.sql")
    void optionalFiltersIncludeAllOutOfStockMatchesAndReturnAnEmptyPageWhenNothingMatches() throws Exception {
        assertThat(codes(get(CATALOG + "?page=2")))
                .containsExactly("SHIRT-020", "SHIRT-023", "SHIRT-021", "SHOES-001", "SHIRT-022");
        assertThat(codes(get(CATALOG + "?type=shirt&page=2"))).containsExactly("SHIRT-023", "SHIRT-021", "SHIRT-022");
        assertThat(codes(get(CATALOG + "?maxPrice=180000")))
                .containsExactly("SHIRT-001", "SHIRT-002", "SHIRT-021");

        HttpResponse<String> allOutOfStock = get(CATALOG + "?type=shoes");
        assertThat(allOutOfStock.statusCode()).isEqualTo(200);
        assertThat(codes(allOutOfStock)).containsExactly("SHOES-001");
        assertThat(JsonPath.<String>read(allOutOfStock.body(), "$.items[0].availability")).isEqualTo("OUT_OF_STOCK");

        for (String query : List.of("?type=unknown", "?page=2147483647")) {
            HttpResponse<String> empty = get(CATALOG + query);
            assertThat(empty.statusCode()).isEqualTo(200);
            assertThat(codes(empty)).isEmpty();
            assertThat(JsonPath.<Integer>read(empty.body(), "$.nextPage")).isNull();
        }
    }

    @Test
    @Sql("/demo/catalog-products.sql")
    void postgresEnforcesProductConstraints() throws Exception {
        String insert = """
                INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                VALUES (?, ?, 'shirt', 'shirt', ?, ?)
                """;
        assertThatThrownBy(() -> jdbc.update(insert, "SHIRT-001", "Duplicate", 100, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, "INVALID-PRICE", "Product", -1, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(insert, "INVALID-NAME", " \t", 100, true))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update(insert, "UNKNOWN-STOCK", "Product", 100, null);
        assertThat(codes(get(CATALOG + "?maxPrice=100"))).doesNotContain("UNKNOWN-STOCK");
    }

    @Test
    void postgresQueryTimeoutIsReportedAsCatalogUnavailable() throws Exception {
        try (Connection connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.execute("LOCK TABLE fashion.products IN ACCESS EXCLUSIVE MODE");
                HttpResponse<String> response = get(CATALOG);
                assertThat(response.statusCode()).isEqualTo(503);
                assertThat(JsonPath.<String>read(response.body(), "$.code")).isEqualTo("CATALOG_UNAVAILABLE");
                assertThat(response.body()).doesNotContain("fashion.product");
            } finally {
                connection.rollback();
            }
        }
    }

    private static List<String> codes(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(200);
        return JsonPath.read(response.body(), "$.items[*].code");
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(15)).GET().build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
