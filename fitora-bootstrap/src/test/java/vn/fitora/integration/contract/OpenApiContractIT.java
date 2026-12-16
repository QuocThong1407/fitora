package vn.fitora.integration.contract;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.agent.IntentClassifier;
import vn.fitora.fashion.routing.MockFashionIntentClassifier;
import vn.fitora.support.OpenApiResponseContract;
import vn.fitora.support.TestJwtTokens;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"fitora.security.dev-user-header=true", "fitora.llm.provider=mock"})
@Import(OpenApiContractIT.ControlledClassifier.class)
class OpenApiContractIT {
    private static final String CHAT = "/api/chat", CATALOG = "/api/catalog/products";
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    @Autowired Blocker blocker;

    @Test
    @Sql("/demo/catalog-products.sql")
    void comparesLiveResponsesAgainstOpenApi() throws Exception {
        var contract = new OpenApiResponseContract();
        UUID owner = UUID.randomUUID(), stranger = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, "contract-owner@test.invalid", stranger, "contract-stranger@test.invalid");

        var products = get(CATALOG + "?type=shirt&maxPrice=300000");
        contract.assertMatches(CATALOG, "get", 200, products);
        contract.assertMatches(CATALOG, "get", 200, get(CATALOG + "?type=unknown"));
        contract.assertMatches(CATALOG, "get", 400, get(CATALOG + "?maxPrice=invalid"));

        var first = post(owner, "{\"message\":\"Gợi ý phối đồ\"}");
        contract.assertMatches(CHAT, "post", 200, first);
        String session = JsonPath.read(first.body(), "$.sessionId");
        contract.assertMatches(CHAT, "post", 200, post(owner, body(session, "Dưới 300 nghìn")));
        contract.assertMatches(CHAT, "post", 400, post(owner, "{\"message\":\"\"}"));
        contract.assertMatches(CHAT, "post", 400, post(owner, "{bad"));
        contract.assertMatches(CHAT, "post", 401, post(null, "{\"message\":\"hello\"}"));
        contract.assertMatches(CHAT, "post", 401, post(UUID.randomUUID(), "{\"message\":\"hello\"}"));
        contract.assertMatches(CHAT, "post", 404, post(stranger, body(session, "hello")));

        try (var pool = Executors.newSingleThreadExecutor()) {
            var active = pool.submit(() -> post(owner, body(session, "hold-contract-test")));
            assertThat(blocker.started.await(10, TimeUnit.SECONDS)).isTrue();
            try { contract.assertMatches(CHAT, "post", 409, post(owner, body(session, "another"))); }
            finally { blocker.release.countDown(); }
            contract.assertMatches(CHAT, "post", 200, active.get(15, TimeUnit.SECONDS));
        }

        // Prove that a malformed body is rejected by the schema validator itself.
        var wrongBody = new HttpResponse<String>() {
            public int statusCode() { return products.statusCode(); }
            public HttpRequest request() { return products.request(); }
            public java.util.Optional<HttpResponse<String>> previousResponse() { return products.previousResponse(); }
            public java.net.http.HttpHeaders headers() { return products.headers(); }
            public String body() { return "{\"items\":\"wrong\",\"nextPage\":null}"; }
            public java.util.Optional<javax.net.ssl.SSLSession> sslSession() { return products.sslSession(); }
            public URI uri() { return products.uri(); }
            public HttpClient.Version version() { return products.version(); }
        };
        assertThatThrownBy(() -> contract.assertMatches(CATALOG, "get", 200, wrongBody))
                .isInstanceOf(AssertionError.class);
    }

    @Test void catalogUnavailableMatchesDocumented503() throws Exception {
        try (Connection connection = jdbc.getDataSource().getConnection(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            try {
                statement.execute("LOCK TABLE fashion.products IN ACCESS EXCLUSIVE MODE");
                new OpenApiResponseContract().assertMatches(CATALOG, "get", 503, get(CATALOG));
            } finally { connection.rollback(); }
        }
    }

    @Test void databaseErrorsMatchDocumentedContracts() throws Exception {
        var contract = new OpenApiResponseContract();
        jdbc.execute("ALTER TABLE fashion.products RENAME TO products_contract_missing");
        try { contract.assertMatches(CATALOG, "get", 500, get(CATALOG)); }
        finally { jdbc.execute("ALTER TABLE fashion.products_contract_missing RENAME TO products"); }

        UUID user = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", user, "failure-contract@test.invalid");
        jdbc.execute("ALTER TABLE agent.messages RENAME TO messages_contract_missing");
        try { contract.assertMatches(CHAT, "post", 503, post(user, "{\"message\":\"hello\"}")); }
        finally { jdbc.execute("ALTER TABLE agent.messages_contract_missing RENAME TO messages"); }
    }

    private static String body(String session, String message) {
        return "{\"sessionId\":\"" + session + "\",\"message\":\"" + message + "\"}";
    }
    private HttpResponse<String> post(UUID user, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + CHAT))
                .header("Content-Type", "application/json; charset=utf-8")
                .timeout(Duration.ofSeconds(15)).POST(HttpRequest.BodyPublishers.ofString(body));
        if (user != null) builder.header("Authorization", "Bearer " + TestJwtTokens.create(user, jdbc, encoder));
        try (var client = HttpClient.newHttpClient()) { return client.send(builder.build(), HttpResponse.BodyHandlers.ofString()); }
    }
    private HttpResponse<String> get(String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(15)).GET().build();
        try (var client = HttpClient.newHttpClient()) { return client.send(request, HttpResponse.BodyHandlers.ofString()); }
    }

    static final class Blocker {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class ControlledClassifier {
        @Bean Blocker blocker() { return new Blocker(); }
        @Bean @Primary IntentClassifier controlledClassifier(Blocker blocker) {
            var delegate = new MockFashionIntentClassifier();
            return (request, intents) -> {
                if (request.message().equals("hold-contract-test")) {
                    blocker.started.countDown();
                    try { if (!blocker.release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                }
                return delegate.classify(request, intents);
            };
        }
    }
}
