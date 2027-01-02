package vn.fitora.integration.catalog;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in live Gemini SSE streaming verification covering AC-01 (multi-chunk grounded content + tool execution).
 */
@EnabledIfSystemProperty(named = "fitora.eval.live-gemini", matches = "true")
@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "fitora.llm.provider=gemini",
        "fitora.llm.gemini.base-url=https://generativelanguage.googleapis.com/v1beta",
        "fitora.tools.catalog.enabled=true",
        "fitora.cache.enabled=false",
        "fitora.instance-id=live-gemini-stream-eval",
        "fitora.run.timeout=60s"
})
@ExtendWith(OutputCaptureExtension.class)
class LiveGeminiStreamEval {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FIXTURE = "/eval/gemini-catalog-vi.json";
    private static final Duration API_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration STREAM_TIMEOUT = Duration.ofSeconds(80);
    private static final String PROMPT =
            "Tư vấn trang phục đi làm. Hãy tra cứu áo sơ mi, mã loại shirt, giá tối đa 300000 VND.";

    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        properties.add("fitora.security.jwt-secret", () -> Base64.getEncoder().encodeToString(secret));
        String model = System.getProperty("fitora.eval.model");
        if (model != null) properties.add("fitora.llm.gemini.model", () -> model);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Value("${fitora.llm.gemini.model}") String model;

    @Test
    void streamsGroundedMultiChunkCatalogTurnWithLiveGemini(CapturedOutput output) throws Exception {
        Fixture fixture;
        try (InputStream input = Objects.requireNonNull(getClass().getResourceAsStream(FIXTURE))) {
            fixture = JSON.readValue(input, Fixture.class);
        }
        Map<String, Product> catalog = seedCatalog(fixture.products());

        try (HttpClient client = HttpClient.newBuilder().connectTimeout(API_TIMEOUT).build()) {
            String token = register(client);

            long startedNanos = System.nanoTime();
            var response = client.send(
                    post("/api/chat/stream", Map.of("message", PROMPT), STREAM_TIMEOUT)
                            .header("Authorization", "Bearer " + token)
                            .header("Accept", "text/event-stream")
                            .build(),
                    HttpResponse.BodyHandlers.ofLines());

            assertThat(response.statusCode()).as("SSE HTTP status").isEqualTo(200);
            assertThat(response.headers().firstValue("Content-Type").orElse(""))
                    .startsWith("text/event-stream");

            List<SseEvent> events = new ArrayList<>();
            long firstEventMs = -1L;
            long firstContentMs = -1L;
            String currentEvent = null;
            StringBuilder currentData = new StringBuilder();

            try (var lines = response.body()) {
                var it = lines.iterator();
                while (it.hasNext()) {
                    String line = it.next();
                    if (line.startsWith("event:")) {
                        currentEvent = line.substring("event:".length()).trim();
                    } else if (line.startsWith("data:")) {
                        if (!currentData.isEmpty()) currentData.append('\n');
                        currentData.append(line.substring("data:".length()).trim());
                    } else if (line.isBlank() && currentEvent != null) {
                        long nowMs = Duration.ofNanos(System.nanoTime() - startedNanos).toMillis();
                        if (firstEventMs < 0L) firstEventMs = nowMs;
                        if (firstContentMs < 0L && "content".equals(currentEvent)) firstContentMs = nowMs;
                        events.add(new SseEvent(currentEvent, currentData.toString()));
                        currentEvent = null;
                        currentData.setLength(0);
                    }
                }
            }
            if (currentEvent != null) {
                long nowMs = Duration.ofNanos(System.nanoTime() - startedNanos).toMillis();
                if (firstEventMs < 0L) firstEventMs = nowMs;
                if (firstContentMs < 0L && "content".equals(currentEvent)) firstContentMs = nowMs;
                events.add(new SseEvent(currentEvent, currentData.toString()));
            }
            long totalMs = Duration.ofNanos(System.nanoTime() - startedNanos).toMillis();

            assertThat(events).isNotEmpty();
            assertThat(events.getFirst().name()).isEqualTo("run_started");
            assertThat(events.getLast().name()).isEqualTo("completed");

            JsonNode startedData = JSON.readTree(events.getFirst().data());
            String runId = startedData.path("runId").asString("");
            String sessionId = startedData.path("sessionId").asString("");
            assertThat(runId).isNotBlank();
            assertThat(sessionId).isNotBlank();

            long contentChunks = events.stream().filter(e -> "content".equals(e.name())).count();
            assertThat(contentChunks).as("AC-01 separate content events").isGreaterThanOrEqualTo(2L);

            JsonNode completedData = JSON.readTree(events.getLast().data());
            JsonNode productsNode = completedData.path("data").path("products");
            List<Product> products = productsNode.isArray()
                    ? List.of(JSON.treeToValue(productsNode, Product[].class))
                    : List.of();
            assertThat(products).isNotEmpty();
            assertThat(products.stream().map(Product::code).toList())
                    .containsExactlyInAnyOrder("EVAL-SHIRT-250", "EVAL-SHIRT-300", "EVAL-SHIRT-OOS");
            for (Product product : products) {
                assertThat(product).isEqualTo(catalog.get(product.code()));
            }

            var runLookup = client.send(
                    HttpRequest.newBuilder(uri("/api/runs/" + runId)).timeout(API_TIMEOUT)
                            .header("Authorization", "Bearer " + token).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(runLookup.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(runLookup.body()).path("status").asString()).isEqualTo("COMPLETED");

            String logs = output.getAll();
            assertThat(logs).contains("tool_finished runId=" + runId
                    + " tool=search_catalog outcome=COMPLETED executed=true");
            assertThat(logs).contains("llm_usage provider=gemini");

            Map<String, Object> summary = new HashMap<>();
            summary.put("model", model);
            summary.put("runId", runId);
            summary.put("firstEventMs", firstEventMs);
            summary.put("firstContentMs", firstContentMs);
            summary.put("totalMs", totalMs);
            summary.put("contentChunks", contentChunks);
            summary.put("eventTypes", events.stream().map(SseEvent::name).toList());
            summary.put("productCount", products.size());
            System.out.println("stream_eval " + JSON.writeValueAsString(summary));
        }
    }

    private Map<String, Product> seedCatalog(List<Product> products) {
        Map<String, Product> catalog = new HashMap<>();
        for (Product product : products) {
            jdbc.update("""
                    INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, product.code(), product.name(), product.type(), product.type(),
                    product.priceVnd(), product.inStock());
            catalog.put(product.code(), product);
        }
        return catalog;
    }

    private String register(HttpClient client) throws Exception {
        UUID suffix = UUID.randomUUID();
        var body = Map.of("email", "gemini-stream-" + suffix + "@example.invalid",
                "password", "Eval-" + suffix);
        var response = client.send(post("/api/auth/register", body, API_TIMEOUT).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("Registration HTTP status").isEqualTo(201);
        return JSON.readTree(response.body()).path("accessToken").asString();
    }

    private HttpRequest.Builder post(String path, Map<String, String> payload, Duration timeout) {
        return HttpRequest.newBuilder(uri(path)).timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(payload)));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    record SseEvent(String name, String data) { }
    record Fixture(List<Product> products) { }
    record Product(String code, String name, String type, int priceVnd, boolean inStock) { }
}
