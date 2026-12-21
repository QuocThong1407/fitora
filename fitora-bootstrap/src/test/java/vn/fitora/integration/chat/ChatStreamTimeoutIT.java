package vn.fitora.integration.chat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.agent.IntentClassifier;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "fitora.llm.provider=mock", "fitora.cache.enabled=false", "fitora.run.timeout=400ms" })
@Import(ChatStreamTimeoutIT.SlowClassifierConfig.class)
class ChatStreamTimeoutIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @Test
    void emitsTimedOutTerminalEventAndPersistsTimedOutRun() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String email = "timeout-" + UUID.randomUUID() + "@example.com";
            var reg = post(client, "/api/auth/register",
                    "{\"email\":\"" + email + "\",\"password\":\"matkhau-demo\"}", null);
            assertThat(reg.statusCode()).isEqualTo(201);
            String token = JsonPath.read(reg.body(), "$.accessToken");

            var response = post(client, "/api/chat/stream", "{\"message\":\"slow-stream\"}", token);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
            assertThat(response.body()).contains("event:run_started", "event:timed_out", "RUN_TIMED_OUT")
                    .doesNotContain("event:completed");

            String runIdLine = response.body().lines()
                    .filter(line -> line.startsWith("data:") && line.contains("RUN_TIMED_OUT"))
                    .findFirst().orElseThrow();
            UUID runId = UUID.fromString(JsonPath.read(runIdLine.substring("data:".length()).trim(), "$.runId"));
            assertThat(jdbc.queryForObject("SELECT status FROM agent.runs WHERE id = ?", String.class, runId))
                    .isEqualTo("TIMED_OUT");
        }
    }

    private HttpResponse<String> post(HttpClient client, String path, String body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class SlowClassifierConfig {
        @Bean
        @Primary
        IntentClassifier slowClassifier() {
            return (request, intents) -> {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted", ex);
                }
                return "unknown";
            };
        }
    }
}
