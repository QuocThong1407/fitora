package vn.fitora.integration.chat;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.tool.Tool;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.support.OpenApiResponseContract;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "fitora.llm.provider=mock", "fitora.tools.catalog.enabled=true",
                "fitora.cache.enabled=false", "fitora.run.capacity=1" })
@Import(ChatStreamIT.ProviderConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ChatStreamIT {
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
    @Autowired ControlledProvider provider;
    @Autowired MeterRegistry meters;

    @Test
    void streamsValidatedCatalogChunksRejectsPreStreamHandlesFailureAndDisconnect(CapturedOutput output)
            throws Exception {
        product("SHIRT-AT-BUDGET", "Office shirt", "shirt", 200_000, true);
        product("SHIRT-EXPENSIVE", "Premium shirt", "shirt", 300_000, true);

        var contract = new OpenApiResponseContract();
        try (HttpClient client = HttpClient.newHttpClient()) {
            String owner = register(client);
            String other = register(client);

            // 1. Grounded multi-content stream (AC-01)
            String secretMessage = "Gợi ý áo sơ mi dưới 200000 đồng bí mật";
            var stream = post(client, "/api/chat/stream", "{\"message\":\"" + secretMessage + "\"}", owner);
            assertThat(stream.statusCode()).isEqualTo(200);
            assertThat(stream.headers().firstValue("Content-Type").orElse("")).startsWith("text/event-stream");
            assertThat(stream.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-cache");
            assertThat(stream.headers().firstValue("X-Accel-Buffering").orElse("")).isEqualTo("no");

            List<SseEvent> events = parseSse(stream.body());
            List<String> names = events.stream().map(SseEvent::name).toList();
            assertThat(names.getFirst()).isEqualTo("run_started");
            assertThat(names.getLast()).isEqualTo("completed");
            assertThat(names).contains("progress");

            List<SseEvent> contents = events.stream().filter(e -> e.name().equals("content")).toList();
            assertThat(contents).hasSize(2);
            assertThat(JsonPath.<Integer>read(contents.get(0).data(), "$.sequence")).isEqualTo(1);
            assertThat(JsonPath.<Integer>read(contents.get(1).data(), "$.sequence")).isEqualTo(2);
            assertThat(names.indexOf("content")).isLessThan(names.indexOf("completed"));

            String deltaJoined = JsonPath.<String>read(contents.get(0).data(), "$.delta")
                    + JsonPath.<String>read(contents.get(1).data(), "$.delta");
            String completedData = events.getLast().data();
            assertThat(JsonPath.<String>read(completedData, "$.reply")).isEqualTo(deltaJoined)
                    .contains("Office shirt", "200000 VND", "còn hàng");
            assertThat(JsonPath.<List<String>>read(completedData, "$.data.products[*].code"))
                    .containsExactly("SHIRT-AT-BUDGET");

            UUID runId = UUID.fromString(JsonPath.read(completedData, "$.runId"));
            UUID sessionId = UUID.fromString(JsonPath.read(completedData, "$.sessionId"));
            assertThat(runStatus(runId)).isEqualTo("COMPLETED");
            assertThat(jdbc.queryForObject(
                    "SELECT content FROM agent.messages WHERE conversation_id = ? AND role = 'ASSISTANT'",
                    String.class, sessionId)).isEqualTo(deltaJoined);

            // 2. Pre-stream rejections while turn is held mid-stream (AC-04)
            provider.armHold();
            int callsBeforeHold = provider.calls.get();
            try (var executor = Executors.newSingleThreadExecutor()) {
                var active = executor.submit(() -> post(client, "/api/chat/stream",
                        "{\"sessionId\":\"" + sessionId + "\",\"message\":\"Gợi ý áo sơ mi hold\"}", owner));
                assertThat(provider.entered.await(10, TimeUnit.SECONDS)).isTrue();

                // Anonymous -> 401
                assertThat(post(client, "/api/chat/stream", "{\"message\":\"hi\"}", null).statusCode()).isEqualTo(401);

                // Wrong owner -> 404
                var denied = post(client, "/api/chat/stream",
                        "{\"sessionId\":\"" + sessionId + "\",\"message\":\"Gợi ý áo sơ mi\"}", other);
                contract.assertMatches("/api/chat/stream", "post", 404, denied);

                // Overlapping same conversation -> 409 CONVERSATION_BUSY (takes priority over overload!)
                var busy = post(client, "/api/chat/stream",
                        "{\"sessionId\":\"" + sessionId + "\",\"message\":\"Gợi ý áo sơ mi\"}", owner);
                contract.assertMatches("/api/chat/stream", "post", 409, busy);
                assertThat(JsonPath.<String>read(busy.body(), "$.code")).isEqualTo("CONVERSATION_BUSY");

                // Different conversation while capacity=1 -> 503 RUN_OVERLOADED, zero DB writes
                UUID overloadRequestId = UUID.randomUUID();
                var overloaded = post(client, "/api/chat/stream",
                        "{\"message\":\"Gợi ý áo sơ mi\",\"requestId\":\"" + overloadRequestId + "\"}", owner);
                contract.assertMatches("/api/chat/stream", "post", 503, overloaded);
                assertThat(JsonPath.<String>read(overloaded.body(), "$.code")).isEqualTo("RUN_OVERLOADED");
                assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.run_requests WHERE request_id = ?",
                        Integer.class, overloadRequestId)).isZero();
                assertThat(provider.calls.get()).isEqualTo(callsBeforeHold + 1);

                provider.release.countDown();
                var heldResult = active.get(10, TimeUnit.SECONDS);
                assertThat(heldResult.statusCode()).isEqualTo(200);
                assertThat(parseSse(heldResult.body()).getLast().name()).isEqualTo("completed");
            } finally {
                provider.release.countDown();
            }

            // 3. Post-admission failure emits terminal failed event and releases capacity
            var failed = post(client, "/api/chat/stream",
                    "{\"message\":\"Gợi ý áo sơ mi với bộ lọc lỗi\"}", owner);
            assertThat(failed.statusCode()).isEqualTo(200);
            List<SseEvent> failedEvents = parseSse(failed.body());
            assertThat(failedEvents.getFirst().name()).isEqualTo("run_started");
            assertThat(failedEvents.getLast().name()).isEqualTo("failed");
            assertThat(JsonPath.<String>read(failedEvents.getLast().data(), "$.code")).isEqualTo("RUN_FAILED");
            assertThat(failed.body()).doesNotContain("private-input");
            UUID failedRunId = UUID.fromString(JsonPath.read(failedEvents.getLast().data(), "$.runId"));
            assertThat(runStatus(failedRunId)).isEqualTo("FAILED");

            // 4. Client disconnect mid-stream still finishes and persists outcome
            provider.armHold();
            UUID disconnectedSession;
            UUID disconnectedRun;
            var disconnectReq = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat/stream"))
                    .header("Authorization", "Bearer " + owner)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"Gợi ý áo sơ mi hold\"}"))
                    .build();
            var rawResp = client.send(disconnectReq, HttpResponse.BodyHandlers.ofInputStream());
            assertThat(rawResp.statusCode()).isEqualTo(200);
            try (InputStream is = rawResp.body();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String startedData = readEventData(reader, "run_started");
                disconnectedRun = UUID.fromString(JsonPath.read(startedData, "$.runId"));
                disconnectedSession = UUID.fromString(JsonPath.read(startedData, "$.sessionId"));
            } // Closing stream simulates abrupt client disconnect before tool completes
            assertThat(provider.entered.await(10, TimeUnit.SECONDS)).isTrue();
            provider.release.countDown();

            assertThat(awaitRunStatus(disconnectedRun, "COMPLETED", Duration.ofSeconds(10))).isTrue();
            assertThat(jdbc.queryForObject(
                    "SELECT count(*) FROM agent.messages WHERE conversation_id = ? AND role = 'ASSISTANT'",
                    Integer.class, disconnectedSession)).isEqualTo(1);
            assertThat(awaitCounter(meters, "fitora.runs.stream.disconnected", 1.0, Duration.ofSeconds(5))).isTrue();

            // Capacity and conversation lock are released after disconnected run finishes
            var afterDisconnect = post(client, "/api/chat/stream",
                    "{\"sessionId\":\"" + disconnectedSession + "\",\"message\":\"Gợi ý áo sơ mi\"}", owner);
            assertThat(afterDisconnect.statusCode()).isEqualTo(200);
            assertThat(parseSse(afterDisconnect.body()).getLast().name()).isEqualTo("completed");

            // 5. Observability & redaction
            assertThat(meters.timer("fitora.runs.stream.first_event").count()).isGreaterThanOrEqualTo(4);
            assertThat(meters.timer("fitora.runs.stream.first_content").count()).isGreaterThanOrEqualTo(3);
            assertThat(output.getAll()).doesNotContain(secretMessage, owner, "private-input");
        }
    }

    private boolean awaitRunStatus(UUID runId, String expected, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (expected.equals(runStatus(runId))) return true;
            Thread.sleep(50);
        }
        return false;
    }

    private boolean awaitCounter(MeterRegistry registry, String name, double minValue, Duration timeout)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (registry.counter(name).count() >= minValue) return true;
            Thread.sleep(50);
        }
        return false;
    }

    private static String readEventData(BufferedReader reader, String targetEvent) throws Exception {
        String currentEvent = null;
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.startsWith("event:")) {
                currentEvent = line.substring("event:".length()).trim();
            } else if (line.startsWith("data:") && targetEvent.equals(currentEvent)) {
                return line.substring("data:".length()).trim();
            }
        }
        throw new IllegalStateException("Stream ended before event: " + targetEvent);
    }

    private static List<SseEvent> parseSse(String body) {
        List<SseEvent> events = new ArrayList<>();
        String name = null;
        StringBuilder data = new StringBuilder();
        for (String line : body.split("\\r?\\n")) {
            if (line.isEmpty()) {
                if (name != null) {
                    events.add(new SseEvent(name, data.toString()));
                    name = null;
                    data.setLength(0);
                }
            } else if (line.startsWith("event:")) {
                name = line.substring("event:".length()).trim();
            } else if (line.startsWith("data:")) {
                if (!data.isEmpty()) data.append('\n');
                data.append(line.substring("data:".length()).trim());
            }
        }
        if (name != null) {
            events.add(new SseEvent(name, data.toString()));
        }
        return events;
    }

    private record SseEvent(String name, String data) { }

    private void product(String code, String name, String type, int price, boolean available) {
        jdbc.update("""
                INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                VALUES (?, ?, ?, ?, ?, ?)
                """, code, name, type, type, price, available);
    }

    private String runStatus(UUID runId) {
        return jdbc.queryForObject("SELECT status FROM agent.runs WHERE id = ?", String.class, runId);
    }

    private String register(HttpClient client) throws Exception {
        String email = "stream-" + UUID.randomUUID() + "@example.com";
        var response = post(client, "/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"matkhau-demo\"}", null);
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.accessToken");
    }

    private HttpResponse<String> post(HttpClient client, String path, String body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProviderConfiguration {
        @Bean
        ControlledProvider controlledProvider() {
            return new ControlledProvider();
        }
    }

    static class ControlledProvider implements ToolCallingModel {
        final AtomicInteger calls = new AtomicInteger();
        volatile CountDownLatch entered = new CountDownLatch(1);
        volatile CountDownLatch release = new CountDownLatch(1);

        void armHold() {
            entered = new CountDownLatch(1);
            release = new CountDownLatch(1);
        }

        @Override
        public Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> allowed, Duration timeout) {
            calls.incrementAndGet();
            String last = messages.getLast().content();
            if (last.contains("hold")) {
                entered.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("hold timeout");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
            }
            if (last.contains("lỗi")) {
                return Optional.of(new ToolCall("search_catalog",
                        Map.of("type", "shirt", "unexpected", "private-input")));
            }
            if (last.contains("200000")) {
                return Optional.of(new ToolCall("search_catalog", Map.of("type", "shirt", "maxPrice", 200_000)));
            }
            return Optional.of(new ToolCall("search_catalog", Map.of("type", "shirt")));
        }

        @Override
        public Optional<Proposal> propose(List<Message> messages, List<Tool.Definition> allowed, Duration timeout) {
            return chooseTool(messages, allowed, timeout).map(call -> new Proposal(call, Optional.of((output, t) -> {
                List<?> products = (List<?>) output.get("products");
                if (products.isEmpty()) return "-";
                return String.valueOf(((Map<?, ?>) products.getFirst()).get("code"));
            })));
        }
    }
}
