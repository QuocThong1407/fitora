package vn.fitora.integration.run;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.agent.IntentClassifier;
import vn.fitora.infrastructure.ai.ImageEmbedder;
import vn.fitora.support.OpenApiResponseContract;
import vn.fitora.support.TestImageRequests;
import vn.fitora.support.TestJwtTokens;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
    @MockitoBean ImageEmbedder imageEmbedder;

    private static final byte[] PNG = TestImageRequests.png();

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
            var imageOverload = imageRequest(token, null, requestId, PNG);
            assertThat(imageOverload.statusCode()).isEqualTo(503);
            assertThat(imageOverload.body()).contains("RUN_OVERLOADED");
            var imageBusy = imageRequest(token, session, null, PNG);
            assertThat(imageBusy.statusCode()).isEqualTo(409);
            assertThat(imageBusy.body()).contains("CONVERSATION_BUSY");
            var imageDenied = imageRequest(otherToken, session, null, PNG);
            assertThat(imageDenied.statusCode()).isEqualTo(404);
            assertThat(imageDenied.body()).contains("CONVERSATION_NOT_FOUND");
            verifyNoInteractions(imageEmbedder);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.run_requests WHERE request_id=?", Integer.class, requestId)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=?", Integer.class, session)).isEqualTo(1);
            assertThat(metrics.counter("fitora.runs.rejected", "reason", "overloaded").count()).isGreaterThanOrEqualTo(1);
            assertThat(metrics.get("fitora.admission.occupied").gauge().value()).isEqualTo(1);
            ControlledClassifier.release.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(200);
            assertThat(request("POST", "{\"message\":\"second\",\"requestId\":\"" + requestId + "\"}", token).statusCode()).isEqualTo(200);
        } finally { ControlledClassifier.release.countDown(); }
    }

    @Test void embeddingFailureIsRecordedAndRetriedRequestsDoNotCallProvider() throws Exception {
        UUID user = UUID.randomUUID(), requestId = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", user, user + "@example.invalid");
        String token = TestJwtTokens.create(user, jdbc, encoder);
        when(imageEmbedder.embedImage(any(), eq("image/png"), any()))
                .thenThrow(new IllegalStateException("test provider failure"));

        var failed = imageRequest(token, null, requestId, PNG);
        assertThat(failed.statusCode()).isEqualTo(503);
        assertThat(failed.body()).contains("IMAGE_EMBEDDING_FAILED").doesNotContain("test provider failure");
        new OpenApiResponseContract().assertMatches("/api/chat/image", "post", 503, failed);
        var repeated = imageRequest(token, null, requestId, PNG);
        assertThat(repeated.statusCode()).isEqualTo(409);
        assertThat(repeated.body()).contains("REQUEST_ALREADY_ACCEPTED", "FAILED");
        new OpenApiResponseContract().assertMatches("/api/chat/image", "post", 409, repeated);
        byte[] differentImage = PNG.clone();
        differentImage[differentImage.length - 1] = 1;
        var conflict = imageRequest(token, null, requestId, differentImage);
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(conflict.body()).contains("REQUEST_ID_CONFLICT");
        verify(imageEmbedder).embedImage(any(), eq("image/png"), any());
        assertThat(jdbc.queryForList("""
                SELECT m.role FROM agent.run_requests q JOIN agent.runs r ON r.id=q.run_id
                JOIN agent.messages m ON m.conversation_id=r.conversation_id WHERE q.request_id=?
                """, String.class, requestId)).containsExactly("USER");
    }

    private HttpResponse<String> imageRequest(String token, UUID session, UUID requestId, byte[] image) throws Exception {
        try (var client = HttpClient.newHttpClient()) {
            return client.send(TestImageRequests.upload(port, token, session, requestId, image),
                    HttpResponse.BodyHandlers.ofString());
        }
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
