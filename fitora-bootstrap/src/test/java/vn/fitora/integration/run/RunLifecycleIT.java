package vn.fitora.integration.run;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.agent.IntentClassifier;
import vn.fitora.core.run.RunStore;
import vn.fitora.support.OpenApiResponseContract;
import vn.fitora.support.TestJwtTokens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RunLifecycleIT.Classifier.class)
class RunLifecycleIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    @DynamicPropertySource static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("fitora.run.timeout", () -> "1s");
        r.add("fitora.run.db.lock-timeout-ms", () -> 200);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    @Autowired RunStore runs;
    @Autowired MeterRegistry meters;
    @Autowired @org.springframework.beans.factory.annotation.Qualifier("recoverInterruptedRuns")
    org.springframework.beans.factory.SmartInitializingSingleton recovery;

    @Test void runStateOwnershipFailureRecoveryAndMetrics(CapturedOutput output) throws Exception {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, owner + "@example.invalid", other, other + "@example.invalid");
        String token = TestJwtTokens.create(owner, jdbc, encoder);
        String stranger = TestJwtTokens.create(other, jdbc, encoder);
        double started = meters.counter("fitora.runs.started").count();
        var ok = request("POST", "/api/chat", "{\"message\":\"hello\"}", token);
        assertThat(ok.statusCode()).isEqualTo(200);
        var contract = new OpenApiResponseContract();
        contract.assertMatches("/api/chat", "post", 200, ok);
        String runId = JsonPath.read(ok.body(), "$.runId");
        String conversation = JsonPath.read(ok.body(), "$.sessionId");
        var found = request("GET", "/api/runs/" + runId, null, token);
        assertThat(found.statusCode()).isEqualTo(200);
        contract.assertMatches("/api/runs/{id}", "get", 200, found);
        assertThat((String) JsonPath.read(found.body(), "$.status")).isEqualTo("COMPLETED");
        assertThat(request("GET", "/api/runs/" + runId, null, stranger).statusCode()).isEqualTo(404);
        assertThat(request("GET", "/api/runs/" + runId, null, null).statusCode()).isEqualTo(401);
        var failure = request("POST", "/api/chat", "{\"sessionId\":\"" + conversation + "\",\"message\":\"fail-classifier\"}", token);
        assertThat(failure.statusCode()).isEqualTo(503);
        contract.assertMatches("/api/chat", "post", 503, failure);
        assertThat(failure.body()).doesNotContain("sensitive test data");
        String failedId = JsonPath.read(failure.body(), "$.runId");
        assertThat((String) JsonPath.read(request("GET", "/api/runs/" + failedId, null, token).body(), "$.status")).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=?", Integer.class,
                UUID.fromString(conversation))).isEqualTo(3);
        assertThat(meters.counter("fitora.runs.started").count()).isEqualTo(started + 2);
        assertThat(meters.counter("fitora.runs.finished", "outcome", "FAILED").count()).isGreaterThanOrEqualTo(1);
        UUID interrupted = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.runs(id,conversation_id,status) VALUES (?,?,'RUNNING')", interrupted, UUID.fromString(conversation));
        recovery.afterSingletonsInstantiated();
        assertThat(runs.find(owner, interrupted).orElseThrow().status()).isEqualTo("INTERRUPTED");
        assertThat(runs.interruptRunning()).isZero();
        assertThat(output.getAll()).contains("run_started", "run_finished");
        assertThat(output.getAll()).doesNotContain("sensitive test data", token, stranger, "fail-classifier");
    }

    @Test void messageAndRunWritesRollBackTogether() {
        UUID owner = UUID.randomUUID(), conversation = UUID.randomUUID(), run = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", owner, owner + "@example.invalid");
        runs.begin(owner, conversation, run, true, "first", 20);
        UUID failedConversation = UUID.randomUUID();
        assertThatThrownBy(() -> runs.begin(owner, failedConversation, run, true, "duplicate run", 20))
                .isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.conversations WHERE id=?", Integer.class, failedConversation)).isZero();
        assertThatThrownBy(() -> runs.complete(owner, conversation, run, "x".repeat(101), "reply"))
                .isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=?", Integer.class, conversation)).isEqualTo(1);
        assertThat(runs.find(owner, run).orElseThrow().status()).isEqualTo("RUNNING");
    }

    @Test void databaseLockFailureReturns503AndPreservesRun() throws Exception {
        UUID owner = UUID.randomUUID(), requestId = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", owner, owner + "@example.invalid");
        String token = TestJwtTokens.create(owner, jdbc, encoder);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var future = executor.submit(() -> request("POST", "/api/chat", "{\"message\":\"db-lock\",\"requestId\":\"" + requestId + "\"}", token));
            assertThat(Classifier.dbEntered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            UUID id = jdbc.queryForObject("SELECT run_id FROM agent.run_requests WHERE user_id=? AND request_id=?", UUID.class, owner, requestId);
            try (var connection = jdbc.getDataSource().getConnection()) {
                connection.setAutoCommit(false);
                try (var statement = connection.prepareStatement("SELECT id FROM agent.runs WHERE id=? FOR UPDATE")) {
                    statement.setObject(1, id);
                    statement.executeQuery();
                }
                Classifier.dbRelease.countDown();
                var response = future.get(10, java.util.concurrent.TimeUnit.SECONDS);
                assertThat(response.statusCode()).isEqualTo(503);
                assertThat(response.body()).contains("RUN_PERSISTENCE_UNAVAILABLE").doesNotContain("SELECT", "lock timeout");
                new OpenApiResponseContract().assertMatches("/api/chat", "post", 503, response);
                connection.rollback();
            }
            assertThat(runs.find(owner, id).orElseThrow().status()).isEqualTo("RUNNING");
        } finally { Classifier.dbRelease.countDown(); }
    }

    @Test void timedOutRunIsRecordedAndLateResultCannotWriteAnAssistantMessage() throws Exception {
        UUID owner = UUID.randomUUID(), strangerId = UUID.randomUUID(), requestId = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, owner + "@example.invalid", strangerId, strangerId + "@example.invalid");
        String token = TestJwtTokens.create(owner, jdbc, encoder), stranger = TestJwtTokens.create(strangerId, jdbc, encoder);
        try {
            var response = request("POST", "/api/chat", "{\"message\":\"slow-classifier\",\"requestId\":\"" + requestId + "\"}", token);
            assertThat(response.statusCode()).isEqualTo(504);
            new OpenApiResponseContract().assertMatches("/api/chat", "post", 504, response);
            assertThat((String) JsonPath.read(response.body(), "$.code")).isEqualTo("RUN_TIMED_OUT");
            String id = JsonPath.read(response.body(), "$.runId"), conversation = JsonPath.read(response.body(), "$.sessionId");
            var found = request("GET", "/api/runs/" + id, null, token);
            new OpenApiResponseContract().assertMatches("/api/runs/{id}", "get", 200, found);
            assertThat((String) JsonPath.read(found.body(), "$.status")).isEqualTo("TIMED_OUT");
            assertThat(request("GET", "/api/runs/" + id, null, stranger).statusCode()).isEqualTo(404);
            assertThat(request("POST", "/api/chat", "{\"sessionId\":\"" + conversation + "\",\"message\":\"hello\"}", token).statusCode()).isEqualTo(409);
            Classifier.release.countDown();
            assertThat(Classifier.finished.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id=? AND role='ASSISTANT'", Integer.class, UUID.fromString(conversation))).isZero();
            assertThat((String) JsonPath.read(request("GET", "/api/runs/" + id, null, token).body(), "$.status")).isEqualTo("TIMED_OUT");
        } finally { Classifier.release.countDown(); }
    }

    @Test void requestIdRecoversLostResponseAndPreventsDuplicateRuns() throws Exception {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID(), requestId = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, owner + "@example.invalid", other, other + "@example.invalid");
        String token = TestJwtTokens.create(owner, jdbc, encoder), stranger = TestJwtTokens.create(other, jdbc, encoder);
        String path = "/api/runs/by-request/" + requestId;
        assertThat(request("GET", path, null, token).statusCode()).isEqualTo(404);
        assertThat(request("GET", "/api/runs/by-request/not-a-uuid", null, token).statusCode()).isEqualTo(400);
        String body = "{\"message\":\"hello\",\"requestId\":\"" + requestId + "\"}";
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            var a = executor.submit(() -> { start.await(); return request("POST", "/api/chat", body, token); });
            var b = executor.submit(() -> { start.await(); return request("POST", "/api/chat", body, token); });
            start.countDown();
            var first = a.get(20, java.util.concurrent.TimeUnit.SECONDS);
            var second = b.get(20, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(java.util.List.of(first.statusCode(), second.statusCode())).containsExactlyInAnyOrder(200, 409);
            var accepted = first.statusCode() == 200 ? first : second;
            var duplicate = first.statusCode() == 409 ? first : second;
            new OpenApiResponseContract().assertMatches("/api/chat", "post", 409, duplicate);
            assertThat((String) JsonPath.read(duplicate.body(), "$.code")).isEqualTo("REQUEST_ALREADY_ACCEPTED");
            String runId = JsonPath.read(accepted.body(), "$.runId");
            assertThat((String) JsonPath.read(duplicate.body(), "$.runId")).isEqualTo(runId);
            var recovered = request("GET", path, null, token);
            assertThat(recovered.statusCode()).isEqualTo(200);
            new OpenApiResponseContract().assertMatches("/api/runs/by-request/{requestId}", "get", 200, recovered);
            assertThat((String) JsonPath.read(recovered.body(), "$.id")).isEqualTo(runId);
            assertThat(request("GET", path, null, stranger).statusCode()).isEqualTo(404);
            assertThat(request("GET", path, null, null).statusCode()).isEqualTo(401);
            var conflict = request("POST", "/api/chat", "{\"message\":\"changed\",\"requestId\":\"" + requestId + "\"}", token);
            assertThat(conflict.statusCode()).isEqualTo(409);
            new OpenApiResponseContract().assertMatches("/api/chat", "post", 409, conflict);
            assertThat((String) JsonPath.read(conflict.body(), "$.code")).isEqualTo("REQUEST_ID_CONFLICT");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.run_requests WHERE user_id=? AND request_id=?",
                    Integer.class, owner, requestId)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.conversations WHERE user_id=?", Integer.class, owner)).isEqualTo(1);
        }
    }
    private HttpResponse<String> request(String method, String path, String body, String token) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) b.header("Authorization", "Bearer " + token);
        if (body == null) b.GET(); else b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        try (var client = HttpClient.newHttpClient()) { return client.send(b.build(), HttpResponse.BodyHandlers.ofString()); }
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class Classifier {
        static final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        static final java.util.concurrent.CountDownLatch finished = new java.util.concurrent.CountDownLatch(1);
        static final java.util.concurrent.CountDownLatch dbEntered = new java.util.concurrent.CountDownLatch(1), dbRelease = new java.util.concurrent.CountDownLatch(1);
        @Bean @Primary IntentClassifier classifier() {
            return (request, intents) -> {
                if (request.message().equals("fail-classifier")) throw new IllegalStateException("sensitive test data");
                if (request.message().equals("db-lock")) {
                    dbEntered.countDown();
                    try { if (!dbRelease.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("test timed out"); }
                    catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
                }
                if (request.message().equals("slow-classifier")) {
                    boolean done = false;
                    while (!done) {
                        try { done = release.await(10, java.util.concurrent.TimeUnit.SECONDS); }
                        catch (InterruptedException ignored) { }
                    }
                    finished.countDown();
                }
                return "unknown";
            };
        }
    }
}
