package vn.fitora;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import io.micrometer.core.instrument.MeterRegistry;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.IntentClassifier;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RunAdmissionIT.ControlledClassifier.class)
class RunAdmissionIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("fitora.run.capacity", () -> 1);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    @Autowired MeterRegistry metrics;

    @Test void admissionRejectsWithoutWritesAndRecoversAfterWorkerFinishes() throws Exception {
        UUID user = UUID.randomUUID(), other = UUID.randomUUID(), session = UUID.randomUUID(), requestId = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')", user, user + "@example.invalid", other, other + "@example.invalid");
        jdbc.update("INSERT INTO agent.conversations(id,user_id) VALUES (?,?)", session, user);
        String token = TestJwtTokens.create(user, jdbc, encoder), otherToken = TestJwtTokens.create(other, jdbc, encoder);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> request("POST", "{\"sessionId\":\"" + session + "\",\"message\":\"hold\"}", token));
            assertThat(ControlledClassifier.entered.await(10, TimeUnit.SECONDS)).isTrue();
            var rejected = request("POST", "{\"message\":\"second\",\"requestId\":\"" + requestId + "\"}", token);
            assertThat(rejected.statusCode()).isEqualTo(503);
            assertThat(rejected.body()).contains("RUN_OVERLOADED").doesNotContain("runId");
            new OpenApiResponseContract().assertMatches("/api/chat", "post", 503, rejected);
            assertThat(request("POST", "{\"sessionId\":\"" + session + "\",\"message\":\"same\"}", token).statusCode()).isEqualTo(409);
            assertThat(request("POST", "{\"sessionId\":\"" + session + "\",\"message\":\"foreign\"}", otherToken).statusCode()).isEqualTo(404);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.run_requests WHERE request_id=?", Integer.class, requestId)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=?", Integer.class, session)).isEqualTo(1);
            assertThat(metrics.counter("fitora.runs.rejected", "reason", "overloaded").count()).isGreaterThanOrEqualTo(1);
            assertThat(metrics.get("fitora.admission.occupied").gauge().value()).isEqualTo(1);
            ControlledClassifier.release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
            assertThat(request("POST", "{\"message\":\"second\",\"requestId\":\"" + requestId + "\"}", token).statusCode()).isEqualTo(200);
        } finally { ControlledClassifier.release.countDown(); }
    }

    private HttpResponse<String> request(String method, String body, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        try (var client = HttpClient.newHttpClient()) { return client.send(request, HttpResponse.BodyHandlers.ofString()); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ControlledClassifier {
        static final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        @Bean @Primary IntentClassifier classifier() {
            return (request, intents) -> {
                if (request.message().equals("hold")) {
                    entered.countDown();
                    try { if (!release.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out"); }
                    catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                }
                return "unknown";
            };
        }
    }
}
