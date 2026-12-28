package vn.fitora.integration.contract;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "springdoc.api-docs.enabled=true", "springdoc.swagger-ui.enabled=true",
                "fitora.cache.enabled=false" })
class SwaggerUiIT {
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

    @Test
    void servesSwaggerUiAndCheckedInOpenApiSpecWhenEnabled() throws Exception {
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            var entry = get(client, "/swagger-ui.html");
            assertThat(entry.statusCode()).isIn(200, 302);

            var index = get(client, "/swagger-ui/index.html");
            assertThat(index.statusCode()).isEqualTo(200);
            assertThat(index.body()).containsIgnoringCase("swagger-ui");

            var initializer = get(client, "/swagger-ui/swagger-initializer.js");
            assertThat(initializer.statusCode()).isEqualTo(200);
            assertThat(initializer.body()).contains("/v3/api-docs/swagger-config");

            var config = get(client, "/v3/api-docs/swagger-config");
            assertThat(config.statusCode()).isEqualTo(200);
            assertThat(config.body()).contains("/openapi/fitora.yaml");

            var spec = get(client, "/openapi/fitora.yaml");
            assertThat(spec.statusCode()).isEqualTo(200);
            assertThat(spec.body()).contains("title: FITORA API", "/api/chat/stream", "/api/catalog/products");

            // Dynamic /v3/api-docs stays denied even when Swagger UI is enabled.
            assertThat(get(client, "/v3/api-docs").statusCode()).isEqualTo(401);
        }
    }

    private HttpResponse<String> get(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
