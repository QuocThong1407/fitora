package vn.fitora.integration.run;

import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.support.OpenApiResponseContract;
import vn.fitora.support.TestImageRequests;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class RunProcessRestartIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @Test void startupMarksARealInterruptedProcessRun() throws Exception {
        Path sourceJar = Path.of("target", "fitora-bootstrap-0.0.1-SNAPSHOT.jar").toAbsolutePath();
        Path jar = Files.createTempFile("fitora-restart-test-", ".jar");
        Files.copy(sourceJar, jar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Process first = null, second = null;
        UUID user = UUID.randomUUID(), conversation = UUID.randomUUID(), run = UUID.randomUUID();
        try {
            int firstPort = freePort();
            first = start(jar, firstPort);
            waitForHealth(first, firstPort);
            try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
                try (var statement = connection.prepareStatement("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')")) {
                    statement.setObject(1, user); statement.setString(2, user + "@example.invalid"); statement.executeUpdate();
                }
                try (var statement = connection.prepareStatement("INSERT INTO agent.conversations(id,user_id) VALUES (?,?)")) {
                    statement.setObject(1, conversation); statement.setObject(2, user); statement.executeUpdate();
                }
                try (var statement = connection.prepareStatement("INSERT INTO agent.runs(id,conversation_id,status,instance_id) VALUES (?,?,'RUNNING','default')")) {
                    statement.setObject(1, run); statement.setObject(2, conversation); statement.executeUpdate();
                }
            }
            first.destroyForcibly();
            assertThat(first.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            first = null;
            int secondPort = freePort();
            second = start(jar, secondPort);
            waitForHealth(second, secondPort);
            try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                 var statement = connection.prepareStatement("SELECT status, finished_at FROM agent.runs WHERE id=?")) {
                statement.setObject(1, run);
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString("status")).isEqualTo("INTERRUPTED");
                    assertThat(rows.getTimestamp("finished_at")).isNotNull();
                }
            }
        } finally {
            stop(first);
            stop(second);
            deleteEventually(jar);
        }
    }

    @Test void duplicateInstanceCannotRecoverAnotherLiveInstancesRun() throws Exception {
        Path sourceJar = Path.of("target", "fitora-bootstrap-0.0.1-SNAPSHOT.jar").toAbsolutePath();
        Path jar = Files.createTempFile("fitora-identity-test-", ".jar");
        Files.copy(sourceJar, jar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Process first = null, duplicate = null, other = null, restarted = null;
        UUID user = UUID.randomUUID(), conversation = UUID.randomUUID(), run = UUID.randomUUID();
        try {
            int firstPort = freePort();
            first = start(jar, firstPort, "replica-a");
            waitForHealth(first, firstPort);
            try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
                try (var statement = connection.prepareStatement("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')")) {
                    statement.setObject(1, user); statement.setString(2, user + "@example.invalid"); statement.executeUpdate();
                }
                try (var statement = connection.prepareStatement("INSERT INTO agent.conversations(id,user_id) VALUES (?,?)")) {
                    statement.setObject(1, conversation); statement.setObject(2, user); statement.executeUpdate();
                }
                try (var statement = connection.prepareStatement("INSERT INTO agent.runs(id,conversation_id,status,instance_id) VALUES (?,?,'RUNNING','replica-a')")) {
                    statement.setObject(1, run); statement.setObject(2, conversation); statement.executeUpdate();
                }
            }
            duplicate = start(jar, freePort(), "replica-a");
            assertThat(duplicate.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(duplicate.exitValue()).isNotZero();
            int otherPort = freePort();
            other = start(jar, otherPort, "replica-b");
            waitForHealth(other, otherPort);
            assertThat(runStatus(run)).isEqualTo("RUNNING");
            stop(first);
            first = null;
            int restartPort = freePort();
            restarted = start(jar, restartPort, "replica-a");
            waitForHealth(restarted, restartPort);
            assertThat(runStatus(run)).isEqualTo("INTERRUPTED");
        } finally {
            stop(first); stop(duplicate); stop(other); stop(restarted);
            deleteEventually(jar);
        }
    }

    @Test void instanceStopsWhenItsPostgresLockSessionIsTerminated() throws Exception {
        Path jar = Files.createTempFile("fitora-lock-loss-", ".jar");
        Files.copy(Path.of("target", "fitora-bootstrap-0.0.1-SNAPSHOT.jar").toAbsolutePath(), jar,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Process instance = null, replacement = null;
        try {
            int port = freePort();
            instance = start(jar, port, "lock-loss-test");
            waitForHealth(instance, port);
            terminateIdentitySession("lock-loss-test");
            int replacementPort = freePort();
            replacement = start(jar, replacementPort, "lock-loss-test");
            assertThat(instance.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(instance.exitValue()).isNotZero();
            waitForHealth(replacement, replacementPort);
            try (var c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                 var s = c.prepareStatement("SELECT generation FROM agent.instance_ownership WHERE instance_id='lock-loss-test'");
                 var rows = s.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getLong(1)).isGreaterThanOrEqualTo(2);
            }
        } finally { stop(instance); stop(replacement); deleteEventually(jar); }
    }

    @Test void lockLossCancelsInFlightImageRequestAndReplacementRecoversRun() throws Exception {
        Path jar = Files.createTempFile("fitora-in-flight-lock-loss-", ".jar");
        Files.copy(Path.of("target", "fitora-bootstrap-0.0.1-SNAPSHOT.jar").toAbsolutePath(), jar,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        var providerEntered = new CountDownLatch(1);
        var releaseProvider = new CountDownLatch(1);
        HttpServer provider = holdImageProvider(providerEntered, releaseProvider);
        String instanceId = "in-flight-lock-loss";
        UUID requestId = UUID.randomUUID();
        String lookupPath = "/api/runs/by-request/" + requestId;
        byte[] image = TestImageRequests.png();
        Process instance = null, replacement = null;
        try (var client = HttpClient.newHttpClient()) {
            int port = freePort();
            instance = start(jar, port, instanceId, "--fitora.llm.provider=gemini",
                    "--fitora.llm.gemini.api-key=fitora-test-token",
                    "--fitora.llm.gemini.base-url=http://127.0.0.1:" + provider.getAddress().getPort() + "/v1beta");
            waitForHealth(instance, port);
            String token = register(client, port);
            var waiting = client.sendAsync(TestImageRequests.upload(port, token, null, requestId, image),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(providerEntered.await(10, TimeUnit.SECONDS)).as("Image request reached the provider").isTrue();
            var admitted = get(client, port, token, lookupPath);
            assertThat(admitted.statusCode()).isEqualTo(200);
            var run = JsonPath.parse(admitted.body());
            assertThat(run.<String>read("$.status")).isEqualTo("RUNNING");
            String runId = run.read("$.id");
            String session = run.read("$.conversationId");
            assertThat(waiting.isDone()).isFalse();

            terminateIdentitySession(instanceId);
            // The provider remains blocked while the original request completes and the process exits.
            var cancelled = waiting.get(15, TimeUnit.SECONDS);
            new OpenApiResponseContract().assertMatches("/api/chat/image", "post", 503, cancelled);
            assertThat(JsonPath.<String>read(cancelled.body(), "$.code")).isEqualTo("INSTANCE_UNAVAILABLE");
            assertThat(instance.waitFor(15, TimeUnit.SECONDS)).isTrue();
            assertThat(instance.exitValue()).isNotZero();
            releaseProvider.countDown();

            int replacementPort = freePort();
            replacement = start(jar, replacementPort, instanceId);
            waitForHealth(replacement, replacementPort);
            var recovered = get(client, replacementPort, token, lookupPath);
            assertThat(recovered.statusCode()).isEqualTo(200);
            var interrupted = JsonPath.parse(recovered.body());
            assertThat(interrupted.<String>read("$.id")).isEqualTo(runId);
            assertThat(interrupted.<String>read("$.conversationId")).isEqualTo(session);
            assertThat(interrupted.<String>read("$.status")).isEqualTo("INTERRUPTED");
            assertThat(interrupted.<String>read("$.errorCode")).isEqualTo("APPLICATION_INTERRUPTED");
            assertThat(interrupted.<String>read("$.finishedAt")).isNotBlank();

            var duplicate = client.send(TestImageRequests.upload(replacementPort, token, null, requestId, image),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(duplicate.statusCode()).isEqualTo(409);
            var match = JsonPath.parse(duplicate.body());
            assertThat(match.<String>read("$.code")).isEqualTo("REQUEST_ALREADY_ACCEPTED");
            assertThat(match.<String>read("$.runId")).isEqualTo(runId);

            var history = get(client, replacementPort, token, "/api/conversations/" + session + "/messages");
            assertThat(history.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<List<String>>read(history.body(), "$.items[*].role")).containsExactly("USER");
        } finally {
            releaseProvider.countDown();
            provider.stop(0);
            stop(instance);
            stop(replacement);
            deleteEventually(jar);
        }
    }

    private static HttpServer holdImageProvider(CountDownLatch entered, CountDownLatch release) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/", exchange -> {
            try (exchange) {
                if (!exchange.getRequestURI().getPath().endsWith(":embedContent")) {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                exchange.getRequestBody().readAllBytes();
                entered.countDown();
                if (!release.await(35, TimeUnit.SECONDS)) {
                    exchange.sendResponseHeaders(500, -1);
                    return;
                }
                byte[] embedding = ("{\"embedding\":{\"values\":[1," + "0,".repeat(766) + "0]}}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, embedding.length);
                exchange.getResponseBody().write(embedding);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        return server;
    }

    private static void terminateIdentitySession(String instanceId) throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.prepareStatement("""
                     SELECT pg_terminate_backend(pid) FROM pg_locks
                     CROSS JOIN (SELECT hashtextextended(?, 0) AS lock_key) ownership
                     WHERE locktype = 'advisory' AND granted AND objsubid = 1
                       AND database = (SELECT oid FROM pg_database WHERE datname = current_database())
                       AND classid::bigint = ((lock_key >> 32) & 4294967295)
                       AND objid::bigint = (lock_key & 4294967295)
                     """)) {
            statement.setString(1, "fitora:instance:" + instanceId);
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).as("Advisory lock for %s", instanceId).isTrue();
                assertThat(rows.getBoolean(1)).isTrue();
                assertThat(rows.next()).isFalse();
            }
        }
    }

    @Test void conversationCanContinueViaAnotherBackendProcess() throws Exception {
        Path jar = Files.createTempFile("fitora-two-http-", ".jar");
        Files.copy(Path.of("target", "fitora-bootstrap-0.0.1-SNAPSHOT.jar").toAbsolutePath(), jar,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Process a = null, b = null;
        try {
            int portA = freePort(), portB = freePort();
            a = start(jar, portA, "http-a"); waitForHealth(a, portA);
            b = start(jar, portB, "http-b"); waitForHealth(b, portB);
            try (var client = HttpClient.newHttpClient()) {
                String token = register(client, portA);
                var first = chat(client, portA, token, "{\"message\":\"hello\"}");
                assertThat(first.statusCode()).isEqualTo(200);
                String session = com.jayway.jsonpath.JsonPath.read(first.body(), "$.sessionId");
                var second = chat(client, portB, token, "{\"message\":\"hello again\",\"sessionId\":\"" + session + "\"}");
                assertThat(second.statusCode()).isEqualTo(200);
                assertThat((String) com.jayway.jsonpath.JsonPath.read(second.body(), "$.sessionId")).isEqualTo(session);
            }
        } finally { stop(a); stop(b); deleteEventually(jar); }
    }

    private static String register(HttpClient client, int port) throws Exception {
        String email = UUID.randomUUID() + "@example.invalid";
        var registration = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + email + "\",\"password\":\"safe-password-123\"}"))
                .timeout(Duration.ofSeconds(15)).build();
        var response = client.send(registration, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.accessToken");
    }

    private static HttpResponse<String> get(HttpClient client, int port, String token, String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> chat(HttpClient client, int port, String token, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat"))
                .header("Content-Type", "application/json").header("Authorization", "Bearer " + token)
                .POST(HttpRequest.BodyPublishers.ofString(body)).timeout(Duration.ofSeconds(15)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String runStatus(UUID run) throws Exception {
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.prepareStatement("SELECT status FROM agent.runs WHERE id=?")) {
            statement.setObject(1, run);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) throw new IllegalStateException("Run not found");
                return rows.getString("status");
            }
        }
    }

    private static Process start(Path jar, int port) throws Exception {
        return start(jar, port, "default");
    }
    private static Process start(Path jar, int port, String instanceId, String... applicationArgs) throws Exception {
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", jar.toString(), "--server.port=" + port));
        command.addAll(List.of(applicationArgs));
        var builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("FITORA_DB_URL", POSTGRES.getJdbcUrl());
        builder.environment().put("FITORA_DB_USERNAME", POSTGRES.getUsername());
        builder.environment().put("FITORA_DB_PASSWORD", POSTGRES.getPassword());
        builder.environment().put("FITORA_JWT_SECRET", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        builder.environment().put("FITORA_LLM_PROVIDER", "mock");
        builder.environment().put("FITORA_INSTANCE_ID", instanceId);
        return builder.start();
    }
    private static void waitForHealth(Process process, int port) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(90).toNanos();
        try (var client = HttpClient.newHttpClient()) {
            while (System.nanoTime() < deadline) {
                if (!process.isAlive()) throw new IllegalStateException("Application process exited during startup");
                try {
                    var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health"))
                            .timeout(Duration.ofSeconds(2)).GET().build();
                    if (client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) return;
                } catch (java.io.IOException ex) { /* server is not ready */ }
                Thread.sleep(200);
            }
        }
        throw new IllegalStateException("Application health did not become ready");
    }
    private static int freePort() throws Exception {
        try (var socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }
    private static void stop(Process process) throws Exception {
        if (process == null) return;
        process.destroyForcibly();
        if (!process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
            throw new IllegalStateException("Application process did not stop");
    }
    private static void deleteEventually(Path file) throws Exception {
        for (int i = 0; i < 20; i++) {
            try { Files.deleteIfExists(file); return; }
            catch (java.nio.file.FileSystemException ex) {
                if (i == 19) { file.toFile().deleteOnExit(); return; }
                Thread.sleep(100);
            }
        }
    }
}
