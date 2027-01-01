package vn.fitora.integration.observability;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.support.TestJwtTokens;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "fitora.llm.provider=mock",
                "fitora.cache.enabled=true",
                "management.server.port=0",
                "management.endpoints.web.exposure.include=health,prometheus"
        })
class PrometheusObservabilityIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @LocalManagementPort int managementPort;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;

    @Test
    void exposesRedactedPrometheusMetricsOnlyOnManagementPort() throws Exception {
        UUID userId = UUID.randomUUID();
        String email = userId + "@example.invalid";
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", userId, email);
        String token = TestJwtTokens.create(userId, jdbc, encoder);
        String secretPrompt = "outfit secret-prompt-marker-xyz";

        try (HttpClient client = HttpClient.newHttpClient()) {
            // Public API port must NEVER expose /actuator/prometheus.
            var publicProm = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/prometheus")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(publicProm.statusCode()).isEqualTo(401);

            // Trigger catalog cache miss + hit.
            assertThat(client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/catalog/products")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            assertThat(client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/catalog/products")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);

            // Trigger sync and streaming chat runs to populate duration, stream, and LLM usage metrics.
            var syncChat = post(client, "/api/chat", "{\"message\":\"" + secretPrompt + "\"}", token);
            assertThat(syncChat.statusCode()).isEqualTo(200);
            var streamChat = post(client, "/api/chat/stream", "{\"message\":\"" + secretPrompt + "\"}", token);
            assertThat(streamChat.statusCode()).isEqualTo(200);
            assertThat(streamChat.body()).contains("completed");

            // Management port exposes Prometheus metrics.
            var prom = client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + managementPort + "/actuator/prometheus")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(prom.statusCode()).isEqualTo(200);
            assertThat(prom.headers().firstValue("Content-Type").orElse("")).startsWith("text/plain");

            String body = prom.body();
            assertThat(body)
                    .contains("fitora_runs_duration_seconds_bucket")
                    .contains("fitora_runs_stream_first_event_seconds_bucket")
                    .contains("fitora_runs_stream_first_content_seconds_bucket")
                    .contains("fitora_llm_calls_total")
                    .contains("fitora_llm_tokens_total")
                    .contains("fitora_llm_estimated_cost_usd_total")
                    .contains("fitora_cache_requests_total")
                    .contains("cache=\"catalog\"")
                    .contains("cache=\"embedding\"")
                    .contains("fitora_cache_hit_rate")
                    .contains("hikaricp_connections_");

            // Ensure no sensitive or high-cardinality values leaked into metric labels/output.
            assertThat(body)
                    .doesNotContain(userId.toString())
                    .doesNotContain(email)
                    .doesNotContain(token)
                    .doesNotContain(secretPrompt);
        }
    }

    private HttpResponse<String> post(HttpClient client, String path, String body, String token) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + token)
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
