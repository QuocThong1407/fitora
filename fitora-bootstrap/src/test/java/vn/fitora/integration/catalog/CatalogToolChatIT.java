package vn.fitora.integration.catalog;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"fitora.llm.provider=mock", "fitora.tools.catalog.enabled=true", "fitora.cache.enabled=false"})
@Import(CatalogToolChatIT.ProviderConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class CatalogToolChatIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeProvider provider;
    @Autowired MeterRegistry meters;

    @Test void stylistReturnsCatalogFactsAndPersistsRunWhileDeniedRequestsSkipTheModel(CapturedOutput output) throws Exception {
        product("SHIRT-AT-BUDGET", "Office shirt", "shirt", 200_000, true);
        product("SHIRT-UNAVAILABLE", "Linen shirt", "shirt", 100_000, false);
        product("SHIRT-EXPENSIVE", "Premium shirt", "shirt", 200_001, true);
        product("DRESS-CHEAP", "Summer dress", "dress", 90_000, true);

        try (HttpClient client = HttpClient.newHttpClient()) {
            String owner = register(client);
            String other = register(client);
            String request = "{\"message\":\"Gợi ý áo sơ mi dưới 200000 đồng\"}";
            assertThat(post(client, "/api/chat", request, null).statusCode()).isEqualTo(401);

            var success = post(client, "/api/chat", request, owner);
            assertThat(success.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(success.body(), "$.agent")).isEqualTo("fashion-stylist");
            assertThat(JsonPath.<String>read(success.body(), "$.reply")).contains("Gợi ý: Office shirt");
            assertThat(JsonPath.<List<String>>read(success.body(), "$.data.products[*].code"))
                    .containsExactly("SHIRT-AT-BUDGET", "SHIRT-UNAVAILABLE");
            assertThat(JsonPath.<List<Integer>>read(success.body(), "$.data.products[*].priceVnd"))
                    .containsExactly(200_000, 100_000);
            assertThat(JsonPath.<List<Boolean>>read(success.body(), "$.data.products[*].inStock"))
                    .containsExactly(true, false);
            assertThat(status(success.body())).isEqualTo("COMPLETED");

            String session = JsonPath.read(success.body(), "$.sessionId");
            assertThat(post(client, "/api/chat", "{\"message\":\"Gợi ý áo\",\"sessionId\":\""
                    + session + "\"}", other).statusCode()).isEqualTo(404);
            assertThat(provider.calls).hasValue(1);
            assertThat(provider.followUps).hasValue(1);

            var empty = post(client, "/api/chat", "{\"message\":\"Gợi ý sản phẩm không có\"}", owner);
            assertThat(empty.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<List<?>>read(empty.body(), "$.data.products")).isEmpty();
            assertThat(status(empty.body())).isEqualTo("COMPLETED");

            var invalid = post(client, "/api/chat", "{\"message\":\"Gợi ý với bộ lọc lỗi\"}", owner);
            assertThat(invalid.statusCode()).isEqualTo(503);
            assertThat(JsonPath.<String>read(invalid.body(), "$.code")).isEqualTo("RUN_FAILED");
            assertThat(status(invalid.body())).isEqualTo("FAILED");
            assertThat(invalid.body()).doesNotContain("private-input");
            assertThat(provider.followUps).hasValue(2);

            assertThat(meters.counter("fitora.tools.attempts", "tool", "search_catalog",
                    "outcome", "COMPLETED").count()).isEqualTo(2);
            assertThat(meters.timer("fitora.tools.execution.duration", "tool", "search_catalog",
                    "outcome", "COMPLETED").count()).isEqualTo(2);
            assertThat(meters.counter("fitora.tools.attempts", "tool", "search_catalog",
                    "outcome", "INVALID_INPUT").count()).isEqualTo(1);
            assertThat(meters.timer("fitora.tools.execution.duration", "tool", "search_catalog",
                    "outcome", "INVALID_INPUT").count()).isZero();
            String runId = JsonPath.read(success.body(), "$.runId");
            assertThat(output.getAll()).contains("tool_finished runId=" + runId + " tool=search_catalog outcome=COMPLETED")
                    .doesNotContain("private-input", "Gợi ý áo sơ mi dưới 200000 đồng");
        }
    }

    private void product(String code, String name, String type, int price, boolean available) {
        jdbc.update("""
                INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                VALUES (?, ?, ?, ?, ?, ?)
                """, code, name, type, type, price, available);
    }

    private String status(String response) {
        return jdbc.queryForObject("SELECT status FROM agent.runs WHERE id = ?", String.class,
                UUID.fromString(JsonPath.read(response, "$.runId")));
    }

    private String register(HttpClient client) throws Exception {
        var response = post(client, "/api/auth/register", "{\"email\":\"" + UUID.randomUUID()
                + "@example.invalid\",\"password\":\"password-123\"}", null);
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.accessToken");
    }

    private HttpResponse<String> post(HttpClient client, String path, String body, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProviderConfiguration {
        @Bean FakeProvider fakeProvider() { return new FakeProvider(); }
    }

    static final class FakeProvider implements ToolCallingModel {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger followUps = new AtomicInteger();

        @Override
        public Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> tools, Duration timeout) {
            calls.incrementAndGet();
            assertThat(tools).extracting(Tool.Definition::name).containsExactly("search_catalog");
            assertThat(timeout).isPositive();
            Map<String, Object> arguments = switch (messages.getLast().content()) {
                case "Gợi ý sản phẩm không có" -> Map.of("type", "boots");
                case "Gợi ý với bộ lọc lỗi" -> Map.of("maxPrice", "private-input");
                default -> Map.of("type", "shirt", "maxPrice", 200_000);
            };
            return Optional.of(new ToolCall("search_catalog", arguments));
        }

        @Override
        public Optional<Proposal> propose(List<Message> messages, List<Tool.Definition> tools, Duration timeout) {
            return chooseTool(messages, tools, timeout).map(call -> new Proposal(call, Optional.of(
                    (result, remaining) -> {
                        followUps.incrementAndGet();
                        assertThat(remaining).isPositive();
                        return ((List<?>) result.get("products")).isEmpty() ? "-" : "SHIRT-AT-BUDGET";
                    })));
        }
    }
}
