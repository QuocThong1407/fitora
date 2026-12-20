package vn.fitora.integration.scenario;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.provider.EmbeddingClient;

import static org.assertj.core.api.Assertions.assertThat;

/** Scenario 5: một user đi hết luồng: đăng ký, lưu số đo, chat, xem lại lịch sử. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "fitora.llm.provider=mock")
class ScenarioHistoryIT {
    private static final String MESSAGE = "Tư vấn size áo mẫu";
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmbeddingClient embeddings;

    @Test void scenario5_fullUserJourneyEndsWithReadableHistory() throws Exception {
        UUID product = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO fashion.products (id, name, category, price, gender, size_chart)
                VALUES (?, 'Áo mẫu', 'shirt', 200000, 'UNISEX',
                        '{"sizes":[{"size":"M","waist":72},{"size":"L","waist":90}]}'::jsonb)
                """, product);
        float[] vector = embeddings.embed(MESSAGE);
        StringBuilder literal = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) literal.append(',');
            literal.append(vector[i]);
        }
        jdbc.update("INSERT INTO fashion.product_embeddings(product_id, embedding) VALUES (?, ?::public.vector)",
                product, literal.append(']').toString());

        try (HttpClient client = HttpClient.newHttpClient()) {
            var reg = send(client, "POST", "/api/auth/register", "{\"email\":\"" + UUID.randomUUID()
                    + "@example.invalid\",\"password\":\"password-123\"}", null);
            assertThat(reg.statusCode()).isEqualTo(201);
            String token = JsonPath.read(reg.body(), "$.accessToken");

            assertThat(send(client, "PATCH", "/api/users/me/measurements", "{\"waistCm\":70}", token).statusCode())
                    .isEqualTo(200);

            var chat = send(client, "POST", "/api/chat", "{\"message\":\"" + MESSAGE + "\"}", token);
            assertThat(chat.statusCode()).isEqualTo(200);
            String session = JsonPath.read(chat.body(), "$.sessionId");

            var list = send(client, "GET", "/api/conversations?limit=10", null, token);
            assertThat(list.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<List<String>>read(list.body(), "$.items[*].id")).contains(session);

            var messages = send(client, "GET", "/api/conversations/" + session + "/messages", null, token);
            assertThat(messages.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<List<String>>read(messages.body(), "$.items[*].content")).hasSize(2).contains(MESSAGE);
        }
    }

    private HttpResponse<String> send(HttpClient client, String method, String path, String body, String token)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}