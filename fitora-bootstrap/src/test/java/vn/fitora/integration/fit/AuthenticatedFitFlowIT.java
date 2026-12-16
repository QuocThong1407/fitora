package vn.fitora.integration.fit;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "fitora.llm.provider=mock")
class AuthenticatedFitFlowIT {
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

    @Test void registeredUsersGetAdviceFromTheirOwnMeasurements() throws Exception {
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

        String first = register();
        String second = register();
        assertThat(request("PATCH", "/api/users/me/measurements", "{\"waistCm\":70}", first).statusCode()).isEqualTo(200);
        assertThat(request("PATCH", "/api/users/me/measurements", "{\"waistCm\":85}", second).statusCode()).isEqualTo(200);

        var chatOne = request("POST", "/api/chat", "{\"message\":\"" + MESSAGE + "\"}", first);
        var chatTwo = request("POST", "/api/chat", "{\"message\":\"" + MESSAGE + "\"}", second);
        assertThat(chatOne.statusCode()).isEqualTo(200);
        assertThat(chatTwo.statusCode()).isEqualTo(200);
        assertThat((String) JsonPath.read(chatOne.body(), "$.agent")).isEqualTo("fit-advisor");
        assertThat((String) JsonPath.read(chatTwo.body(), "$.agent")).isEqualTo("fit-advisor");
        assertThat((String) JsonPath.read(chatOne.body(), "$.data.productId")).isEqualTo(product.toString());
        assertThat((String) JsonPath.read(chatOne.body(), "$.data.size")).isEqualTo("M");
        assertThat((String) JsonPath.read(chatTwo.body(), "$.data.size")).isEqualTo("L");
        assertThat((java.util.List<String>) JsonPath.read(chatOne.body(), "$.data.usedMeasurements")).contains("waist");
        String conversation = JsonPath.read(chatOne.body(), "$.sessionId");
        assertThat(request("POST", "/api/chat", "{\"sessionId\":\"" + conversation
                + "\",\"message\":\"size áo\"}", second).statusCode()).isEqualTo(404);
        assertThat(request("POST", "/api/chat", "{\"message\":\"" + MESSAGE + "\"}", null).statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id = ?",
                Integer.class, UUID.fromString(conversation))).isEqualTo(2);
    }

    private String register() throws Exception {
        var response = request("POST", "/api/auth/register", "{\"email\":\"" + UUID.randomUUID()
                + "@example.invalid\",\"password\":\"password-123\"}", null);
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.accessToken");
    }

    private HttpResponse<String> request(String method, String path, String body, String access) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (access != null) builder.header("Authorization", "Bearer " + access);
        try (var client = HttpClient.newHttpClient()) {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
