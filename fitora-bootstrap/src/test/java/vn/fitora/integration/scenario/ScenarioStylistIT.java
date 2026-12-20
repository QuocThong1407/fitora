package vn.fitora.integration.scenario;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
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

/** Scenario 1 và 2: Fashion Stylist theo ngân sách, và hỏi lại rồi trả kết quả (nhiều lượt). */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"fitora.llm.provider=mock", "fitora.tools.catalog.enabled=true", "fitora.cache.enabled=false"})
@Import(ScenarioStylistIT.ProviderConfiguration.class)
class ScenarioStylistIT {
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void seed() {
        jdbc.update("DELETE FROM fashion.products");
        product("SHIRT-AT-BUDGET", "Office shirt", "shirt", 200_000, true);
        product("SHIRT-UNAVAILABLE", "Linen shirt", "shirt", 100_000, false);
        product("SHIRT-EXPENSIVE", "Premium shirt", "shirt", 200_001, true);
        product("DRESS-CHEAP", "Summer dress", "dress", 90_000, true);
    }

    @Test void scenario1_stylistRecommendsWithinBudget() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String token = register(client);
            var response = post(client, "/api/chat", "{\"message\":\"Gợi ý áo sơ mi dưới 200000 đồng\"}", token);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(response.body(), "$.agent")).isEqualTo("fashion-stylist");
            assertThat(JsonPath.<List<String>>read(response.body(), "$.data.products[*].code"))
                    .containsExactly("SHIRT-AT-BUDGET", "SHIRT-UNAVAILABLE");
            assertThat(JsonPath.<List<Integer>>read(response.body(), "$.data.products[*].priceVnd"))
                    .containsExactly(200_000, 100_000);
            assertThat(JsonPath.<List<Boolean>>read(response.body(), "$.data.products[*].inStock"))
                    .containsExactly(true, false);
        }
    }

    @Test void scenario2_stylistAsksThenAnswersInTheSameSession() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String token = register(client);
            var clarify = post(client, "/api/chat", "{\"message\":\"Gợi ý đồ đi làm, tối đa 200000 đồng\"}", token);
            assertThat(clarify.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(clarify.body(), "$.reply")).isEqualTo(
                    "Bạn muốn tìm loại sản phẩm nào, ví dụ áo sơ mi, quần jeans hay giày?");

            String session = JsonPath.read(clarify.body(), "$.sessionId");
            var answer = post(client, "/api/chat",
                    "{\"message\":\"Áo sơ mi\",\"sessionId\":\"" + session + "\"}", token);
            assertThat(answer.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(answer.body(), "$.sessionId")).isEqualTo(session);
            assertThat(JsonPath.<List<String>>read(answer.body(), "$.data.products[*].code"))
                    .containsExactly("SHIRT-AT-BUDGET", "SHIRT-UNAVAILABLE");
        }
    }

    private void product(String code, String name, String type, int price, boolean available) {
        jdbc.update("""
                INSERT INTO fashion.products (code, name, category, product_type, price, in_stock)
                VALUES (?, ?, ?, ?, ?, ?)
                """, code, name, type, type, price, available);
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

    /** Rút gọn từ FakeProvider của CatalogToolChatIT, cùng hành vi cho các câu dùng ở đây. */
    static final class FakeProvider implements ToolCallingModel {
        @Override
        public Optional<ToolCall> chooseTool(List<Message> messages, List<Tool.Definition> tools, Duration timeout) {
            return Optional.of(new ToolCall("search_catalog", Map.of("type", "shirt", "maxPrice", 200_000)));
        }

        @Override
        public Optional<Proposal> propose(List<Message> messages, List<Tool.Definition> tools, Duration timeout) {
            return chooseTool(messages, tools, timeout).map(call -> new Proposal(call, Optional.of(
                    (result, remaining) -> ((List<?>) result.get("products")).isEmpty() ? "-" : "SHIRT-AT-BUDGET")));
        }
    }
}