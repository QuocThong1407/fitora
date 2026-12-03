package vn.fitora;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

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
                try (var statement = connection.prepareStatement("INSERT INTO agent.runs(id,conversation_id,status) VALUES (?,?,'RUNNING')")) {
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

    private static Process start(Path jar, int port) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", jar.toString(), "--server.port=" + port);
        builder.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("FITORA_DB_URL", POSTGRES.getJdbcUrl());
        builder.environment().put("FITORA_DB_USERNAME", POSTGRES.getUsername());
        builder.environment().put("FITORA_DB_PASSWORD", POSTGRES.getPassword());
        builder.environment().put("FITORA_JWT_SECRET", "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        builder.environment().put("FITORA_LLM_PROVIDER", "mock");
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
