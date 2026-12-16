package vn.fitora.integration.run;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.builder.SpringApplicationBuilder;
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
import vn.fitora.core.agent.IntentClassifier;
import vn.fitora.FitoraBackendApplication;
import vn.fitora.support.TestJwtTokens;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "fitora.instance-id=timeout-a", "fitora.run.timeout=2s", "fitora.llm.provider=mock" })
@Import(CrossInstanceAdmissionIT.Workers.class)
class CrossInstanceAdmissionIT {
    private static final String FIRST_ID = "timeout-a";
    private static final String SECOND_ID = "timeout-b";
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int portA;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;

    @Test void anotherInstanceIsBusyUntilTimedOutWorkerExits() throws Exception {
        UUID user = UUID.randomUUID(), session = UUID.randomUUID(), secondRequest = UUID.randomUUID();
        UUID independentSession = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", user, user + "@example.invalid");
        jdbc.update("INSERT INTO agent.conversations(id,user_id) VALUES (?,?), (?,?)", session, user, independentSession, user);
        String token = TestJwtTokens.create(user, jdbc, encoder);

        try (var backendB = new SpringApplicationBuilder(FitoraBackendApplication.class, Workers.class)
                .registerShutdownHook(false)
                .run("--server.port=0", "--fitora.instance-id=" + SECOND_ID, "--fitora.llm.provider=mock",
                        "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                        "--spring.datasource.username=" + POSTGRES.getUsername(),
                        "--spring.datasource.password=" + POSTGRES.getPassword());
             var client = HttpClient.newHttpClient()) {
            int portB = backendB.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            try {
                var first = client.sendAsync(chat(portA, token, session, "hold", UUID.randomUUID()),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(Workers.entered.await(10, TimeUnit.SECONDS)).isTrue();
                var timeout = first.get(10, TimeUnit.SECONDS);
                assertThat(timeout.statusCode()).isEqualTo(504);
                assertThat(JsonPath.<String>read(timeout.body(), "$.code")).isEqualTo("RUN_TIMED_OUT");
                UUID firstRun = UUID.fromString(JsonPath.read(timeout.body(), "$.runId"));
                assertThat(Workers.interrupted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(Workers.thread.get().isAlive()).isTrue();
                assertThat(jdbc.queryForObject("SELECT status FROM agent.runs WHERE id=?", String.class, firstRun))
                        .isEqualTo("TIMED_OUT");

                var overlapping = client.send(chat(portB, token, session, "next", secondRequest),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(overlapping.statusCode()).as("Backend B while A still owns the worker").isEqualTo(409);
                assertThat(JsonPath.<String>read(overlapping.body(), "$.code")).isEqualTo("CONVERSATION_BUSY");
                assertThat(Workers.secondCalls.get()).isZero();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.run_requests WHERE request_id=?",
                        Integer.class, secondRequest)).isZero();
                assertThat(jdbc.queryForList("SELECT role FROM agent.messages WHERE conversation_id=?",
                        String.class, session)).containsExactly("USER");

                var independent = client.send(chat(portB, token, independentSession, "independent", UUID.randomUUID()),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(independent.statusCode()).isEqualTo(200);
                assertThat(Workers.thread.get().isAlive()).isTrue();

                Workers.release.countDown();
                assertThat(Workers.thread.get().join(Duration.ofSeconds(10))).isTrue();
                var retried = client.send(chat(portB, token, session, "next", secondRequest),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(retried.statusCode()).isEqualTo(200);
                assertThat(Workers.secondCalls.get()).isEqualTo(2);
                assertThat(jdbc.queryForList("""
                        SELECT status FROM agent.runs WHERE conversation_id=? ORDER BY started_at
                        """, String.class, session)).containsExactly("TIMED_OUT", "COMPLETED");
            } finally {
                Workers.release.countDown();
            }
        }
    }

    private static HttpRequest chat(int port, String token, UUID session, String text, UUID requestId) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"sessionId":"%s","message":"%s","requestId":"%s"}
                        """.formatted(session, text, requestId))).build();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Workers {
        static final CountDownLatch entered = new CountDownLatch(1);
        static final CountDownLatch interrupted = new CountDownLatch(1);
        static final CountDownLatch release = new CountDownLatch(1);
        static final AtomicReference<Thread> thread = new AtomicReference<>();
        static final AtomicInteger secondCalls = new AtomicInteger();

        @Bean @Primary IntentClassifier controlledClassifier(@Value("${fitora.instance-id}") String instance) {
            return (request, intents) -> {
                if (instance.equals(SECOND_ID)) secondCalls.incrementAndGet();
                if (instance.equals(FIRST_ID) && request.message().equals("hold")) {
                    thread.set(Thread.currentThread());
                    entered.countDown();
                    try {
                        release.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        interrupted.countDown();
                        try {
                            release.await(30, TimeUnit.SECONDS);
                        } catch (InterruptedException again) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
                return "unknown";
            };
        }
    }
}
