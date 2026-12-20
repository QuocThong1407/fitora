package vn.fitora.integration.scenario;

import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.infrastructure.ai.ImageEmbedder;
import vn.fitora.support.TestImageRequests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** Scenario 4: Visual Search, gửi ảnh và nhận sản phẩm tương đồng. */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "fitora.llm.provider=mock")
class ScenarioVisualSearchIT {
        @Container
        static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
                        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

        @DynamicPropertySource
        static void database(DynamicPropertyRegistry registry) {
                registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
                registry.add("spring.datasource.username", POSTGRES::getUsername);
                registry.add("spring.datasource.password", POSTGRES::getPassword);
        }

        @LocalServerPort
        int port;
        @Autowired
        JdbcTemplate jdbc;
        @Autowired
        EmbeddingClient embeddings;
        @MockitoBean
        ImageEmbedder imageEmbedder;

        @Test
        void scenario4_visualSearchReturnsTheSimilarProduct() throws Exception {
                float[] vector = embeddings.embed("ao so mi trang");
                StringBuilder literal = new StringBuilder("[");
                for (int i = 0; i < vector.length; i++) {
                        if (i > 0)
                                literal.append(',');
                        literal.append(vector[i]);
                }
                UUID product = UUID.randomUUID();
                jdbc.update("""
                                INSERT INTO fashion.products (id, code, name, category, product_type, price, gender, in_stock)
                                VALUES (?, 'VS-1', 'Áo ảnh mẫu', 'shirt', 'shirt', 200000, 'UNISEX', true)
                                """,
                                product);
                jdbc.update("INSERT INTO fashion.product_embeddings_mm(product_id, embedding) VALUES (?, ?::public.vector)",
                                product, literal.append(']').toString());
                when(imageEmbedder.embedImage(any(), eq("image/png"), any())).thenReturn(vector);

                try (HttpClient client = HttpClient.newHttpClient()) {
                        var reg = client.send(HttpRequest
                                        .newBuilder(java.net.URI
                                                        .create("http://127.0.0.1:" + port + "/api/auth/register"))
                                        .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                                        .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"" + UUID.randomUUID()
                                                        + "@example.invalid\",\"password\":\"password-123\"}"))
                                        .build(),
                                        HttpResponse.BodyHandlers.ofString());
                        assertThat(reg.statusCode()).isEqualTo(201);
                        String token = JsonPath.read(reg.body(), "$.accessToken");

                        var response = client.send(
                                        TestImageRequests.upload(port, token, null, null, TestImageRequests.png()),
                                        HttpResponse.BodyHandlers.ofString());
                        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
                        assertThat(JsonPath.<String>read(response.body(), "$.agent")).isEqualTo("visual-search");
                        assertThat(JsonPath.<java.util.List<String>>read(response.body(),
                                        "$.data.products[*].productId"))
                                        .contains(product.toString());
                        assertThat(JsonPath.<java.util.List<String>>read(response.body(), "$.data.products[*].name"))
                                        .contains("Áo ảnh mẫu");
                }
        }
}