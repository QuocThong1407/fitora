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

/** Scenario 3: Fit Advisor tư vấn size theo số đo đã lưu trong profile. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "fitora.llm.provider=mock")
class ScenarioFitIT {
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

    @Test void scenario3_fitAdvisorUsesStoredMeasurements() throws Exception {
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
            String slim = register(client);
            String broad = register(client);
            assertThat(send(client, "PATCH", "/api/users/me/measurements", "{\"waistCm\":70}", slim).statusCode()).isEqualTo(200);
            assertThat(send(client, "PATCH", "/api/users/me/measurements", "{\"waistCm\":85}", broad).statusCode()).isEqualTo(200);

            var first = send(client, "POST", "/api/chat", "{\"message\":\"" + MESSAGE + "\"}", slim);
            var second = send(client, "POST", "/api/chat", "{\"message\":\"" + MESSAGE + "\"}", broad);
            assertThat(first.statusCode()).isEqualTo(200);
            assertThat(second.statusCode()).isEqualTo(200);
            assertThat(JsonPath.<String>read(first.body(), "$.agent")).isEqualTo("fit-advisor");
            assertThat(JsonPath.<String>read(first.body(), "$.data.size")).isEqualTo("M");
            assertThat(JsonPath.<String>read(second.body(), "$.data.size")).isEqualTo("L");
            assertThat(JsonPath.<List<String>>read(first.body(), "$.data.usedMeasurements")).contains("waist");
        }
    }

    private String register(HttpClient client) throws Exception {
        var response = send(client, "POST", "/api/auth/register", "{\"email\":\"" + UUID.randomUUID()
                + "@example.invalid\",\"password\":\"password-123\"}", null);
        assertThat(response.statusCode()).isEqualTo(201);
        return JsonPath.read(response.body(), "$.accessToken");
    }

    private HttpResponse<String> send(HttpClient client, String method, String path, String body, String token)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}