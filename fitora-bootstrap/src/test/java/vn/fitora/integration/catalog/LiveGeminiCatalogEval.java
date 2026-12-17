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

@EnabledIfSystemProperty(named = "fitora.eval.live-gemini", matches = "true")
@Testcontainers
@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "fitora.llm.provider=gemini",
        "fitora.llm.gemini.base-url=https://generativelanguage.googleapis.com/v1beta",
        "fitora.tools.catalog.enabled=true",
        "fitora.cache.enabled=false",
        "fitora.instance-id=live-gemini-catalog-eval",
        "fitora.run.timeout=60s"
})
@ExtendWith(OutputCaptureExtension.class)
class LiveGeminiCatalogEval {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FIXTURE = "/eval/gemini-catalog-vi.json";
    private static final String CATALOG = "search_catalog";
    private static final Duration CHAT_TIMEOUT = Duration.ofSeconds(80);
    private static final Duration API_TIMEOUT = Duration.ofSeconds(15);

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
    void evaluatesVietnameseChatWithLiveGemini(CapturedOutput output) throws Exception {
        Fixture fixture;
        try (InputStream input = Objects.requireNonNull(getClass().getResourceAsStream(FIXTURE))) {
            fixture = JSON.readValue(input, Fixture.class);
        }
        String selected = System.getProperty("fitora.eval.case");
        List<Scenario> scenarios = fixture.scenarios().stream()
                .filter(scenario -> selected == null || scenario.id().equals(selected))
                .toList();
        assertThat(scenarios).as("Scenarios matching fitora.eval.case").isNotEmpty();

        Map<String, Product> catalog = seedCatalog(fixture.products());
        List<String> failures = new ArrayList<>();
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(API_TIMEOUT).build()) {
            String token = register(client);
            for (Scenario scenario : scenarios) {
                String session = "";
                for (int index = 0; index < scenario.turns().size(); index++) {
                    Turn turn = scenario.turns().get(index);
                    String label = scenario.id() + "/" + (index + 1);
                    TurnResult result = chat(client, token, session, turn.message(), output);
                    List<String> errors = check(result, session, turn.expected(), catalog);
                    String verdict = errors.isEmpty() ? (turn.expected() == null ? "OBSERVED" : "PASS") : "FAIL";
                    System.out.println("catalog_eval " + JSON.writeValueAsString(
                            new Evaluation(model, label, verdict, result, errors)));
                    if (!errors.isEmpty()) {
                        failures.add(label + ": " + String.join(", ", errors));
                        break; // A failed turn cannot supply reliable context for a follow-up.
                    }
                    session = result.sessionId();
                }
            }
        }
        assertThat(failures).as("Failed live Gemini catalog scenarios").isEmpty();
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
        var body = Map.of("email", "gemini-eval-" + suffix + "@example.invalid",
                "password", "Eval-" + suffix);
        var response = client.send(post("/api/auth/register", body, API_TIMEOUT).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("Registration HTTP status").isEqualTo(201);
        return JSON.readTree(response.body()).path("accessToken").asString();
    }

    private TurnResult chat(HttpClient client, String token, String session, String message, CapturedOutput output)
            throws Exception {
        Map<String, String> body = session.isEmpty()
                ? Map.of("message", message)
                : Map.of("message", message, "sessionId", session);
        long started = System.nanoTime();
        var response = client.send(post("/api/chat", body, CHAT_TIMEOUT)
                .header("Authorization", "Bearer " + token).build(), HttpResponse.BodyHandlers.ofString());
        long latencyMs = Duration.ofNanos(System.nanoTime() - started).toMillis();
        JsonNode chat = JSON.readTree(response.body());
        String runId = chat.path("runId").asString("");
        String agent = chat.path("agent").asString("");
        String runStatus = "";
        List<String> toolEvents = List.of();
        if (!runId.isEmpty()) {
            var statusRequest = HttpRequest.newBuilder(uri("/api/runs/" + runId)).timeout(API_TIMEOUT)
                    .header("Authorization", "Bearer " + token).build();
            var statusResponse = client.send(statusRequest, HttpResponse.BodyHandlers.ofString());
            assertThat(statusResponse.statusCode()).as("Run lookup HTTP status for %s", runId).isEqualTo(200);
            JsonNode run = JSON.readTree(statusResponse.body());
            agent = run.path("agent").asString(agent);
            runStatus = run.path("status").asString("");
            String marker = "tool_finished runId=" + runId + " ";
            toolEvents = output.getAll().lines().filter(line -> line.contains(marker))
                    .map(line -> line.substring(line.indexOf(marker) + marker.length())).toList();
        }
        JsonNode productNode = chat.path("data").path("products");
        List<Product> products = null;
        if (!productNode.isMissingNode()) {
            products = List.of(JSON.treeToValue(productNode, Product[].class));
        }
        return new TurnResult(response.statusCode(), runId, chat.path("sessionId").asString(""), runStatus,
                agent, chat.path("reply").asString(""), products, latencyMs, toolEvents);
    }

    private HttpRequest.Builder post(String path, Map<String, String> payload, Duration timeout) {
        return HttpRequest.newBuilder(uri(path)).timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(payload)));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static List<String> check(TurnResult result, String session, Expected expected, Map<String, Product> catalog) {
        List<String> errors = new ArrayList<>();
        if (result.http() != 200 || !"COMPLETED".equals(result.runStatus())) errors.add("run did not complete");
        if (result.sessionId().isEmpty() || (!session.isEmpty() && !session.equals(result.sessionId()))) {
            errors.add("missing or changed conversation session");
        }
        boolean completedTool = result.toolEvents().size() == 1
                && result.toolEvents().getFirst().startsWith("tool=" + CATALOG + " outcome=COMPLETED executed=true ");
        if (!result.toolEvents().isEmpty() && !completedTool) errors.add("unexpected tool event");
        if ((result.products() != null) != completedTool) errors.add("catalog response and execution disagree");
        if (result.products() != null && result.products().stream()
                .anyMatch(product -> !product.equals(catalog.get(product.code())))) {
            errors.add("product facts differ from the seeded catalog");
        }
        if (result.products() != null) {
            var recommended = result.products().stream()
                    .filter(product -> result.reply().endsWith(recommendation(product)))
                    .findFirst();
            if (result.reply().contains(" Gợi ý: ") && recommended.isEmpty()) {
                errors.add("recommendation does not match a returned catalog row");
            }
            if (expected != null && expected.productCodes() != null && !expected.productCodes().isEmpty()) {
                if (recommended.isEmpty()) {
                    errors.add("missing product selection after the catalog lookup");
                } else if (!recommended.get().inStock() && result.products().stream().anyMatch(Product::inStock)) {
                    errors.add("selected an out-of-stock product while in-stock matches were available");
                }
            }
        }
        if (expected != null) {
            if (!expected.agent().equals(result.agent())) errors.add("expected agent " + expected.agent());
            if (expected.catalogCalls() != result.toolEvents().size()) errors.add("expected catalog call count "
                    + expected.catalogCalls());
            if (expected.reply() != null && !expected.reply().equals(result.reply())) {
                errors.add("expected clarification about product type");
            }
            List<String> codes = result.products() == null ? null
                    : result.products().stream().map(Product::code).toList();
            if (!Objects.equals(expected.productCodes(), codes)) errors.add("expected product codes "
                    + expected.productCodes());
        }
        return errors;
    }

    private static String recommendation(Product product) {
        String stock = product.inStock() ? "còn hàng" : "hết hàng";
        return " Gợi ý: " + product.name() + " (" + product.priceVnd() + " VND, " + stock + ").";
    }

    record Fixture(List<Product> products, List<Scenario> scenarios) { }
    record Product(String code, String name, String type, int priceVnd, boolean inStock) { }
    record Scenario(String id, List<Turn> turns) { }
    record Turn(String message, Expected expected) { }
    record Expected(String agent, int catalogCalls, List<String> productCodes, String reply) { }
    record TurnResult(int http, String runId, String sessionId, String runStatus, String agent,
            String reply, List<Product> products, long latencyMs, List<String> toolEvents) { }
    record Evaluation(String model, String scenario, String verdict, TurnResult result, List<String> errors) { }
}
