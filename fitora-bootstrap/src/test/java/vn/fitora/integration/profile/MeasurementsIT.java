package vn.fitora.integration.profile;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.fashion.fit.MeasurementProvider;
import vn.fitora.fashion.fit.FitAdvisorAgent;
import vn.fitora.fashion.fit.ProductSizeChart;
import vn.fitora.fashion.fit.SizeEntry;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.RetrievedProduct;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.support.OpenApiResponseContract;
import vn.fitora.support.TestJwtTokens;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "fitora.security.dev-user-header=true")
class MeasurementsIT {
    private static final String PATH = "/api/users/me/measurements";
    @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    @Autowired MeasurementProvider provider;

    @Test void updateClearValidateAndReadThroughFitAdvisorPort() throws Exception {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, "measurement-owner@test.invalid", other, "measurement-other@test.invalid");
        jdbc.update("INSERT INTO fashion.user_profiles(user_id, style_preference, gender) VALUES (?, 'casual', 'FEMALE')", owner);
        var contract = new OpenApiResponseContract();

        var first = patch(owner, "{\"heightCm\":170.5,\"waistCm\":70}");
        contract.assertMatches(PATH, "patch", 200, first);
        assertThat(provider.find(owner).orElseThrow().heightCm()).isEqualTo(170.5);
        assertThat(provider.find(owner).orElseThrow().waistCm()).isEqualTo(70.0);
        var next = patch(owner, "{\"heightCm\":null,\"weightKg\":60.1}");
        contract.assertMatches(PATH, "patch", 200, next);
        var saved = provider.find(owner).orElseThrow();
        assertThat(saved.heightCm()).isNull();
        assertThat(saved.waistCm()).isEqualTo(70.0);
        assertThat(saved.weightKg()).isEqualTo(60.1);
        UUID productId = UUID.randomUUID();
        var product = new RetrievedProduct(productId, "Áo", "shirt", Gender.UNISEX, "", List.of(), 200000, 0.95);
        var chart = new ProductSizeChart(productId, "Áo", "shirt", List.of(
                new SizeEntry("M", null, 72.0, null, null, null, null, null)));
        var fit = new FitAdvisorAgent(text -> new float[EmbeddingClient.DIMENSIONS], (vector, filter, k) -> List.of(product),
                id -> Optional.of(chart), provider);
        assertThat(fit.handle(new AgentRequest(owner, UUID.randomUUID(), "size áo", null, null)).data())
                .containsEntry("size", "M");
        assertThat(jdbc.queryForObject("SELECT style_preference FROM fashion.user_profiles WHERE user_id=?", String.class, owner)).isEqualTo("casual");
        assertThat(jdbc.queryForObject("SELECT gender FROM fashion.user_profiles WHERE user_id=?", String.class, owner)).isEqualTo("FEMALE");

        contract.assertMatches(PATH, "patch", 200, patch(other, "{\"hipCm\":9999.9}"));
        assertThat(provider.find(other).orElseThrow().hipCm()).isEqualTo(9999.9);
        assertThat(provider.find(owner).orElseThrow().hipCm()).isNull();
        for (String invalid : new String[] { "{}", "{\"heightCm\":0}", "{\"heightCm\":-1}",
                "{\"heightCm\":10000}", "{\"heightCm\":1.23}", "{\"heightCm\":1.20}",
                "{\"heightCm\":\"170\"}", "{\"userId\":\"" + other + "\"}", "[]", "{bad",
                "{\"heightCm\":170,\"heightCm\":180}", "{\"heightCm\":170} {}" }) {
            contract.assertMatches(PATH, "patch", 400, patch(owner, invalid));
        }
        contract.assertMatches(PATH, "patch", 401, patch(null, "{\"heightCm\":170}"));
        contract.assertMatches(PATH, "patch", 401, patch(UUID.randomUUID(), "{\"heightCm\":170}"));
        assertThat(provider.find(owner).orElseThrow().waistCm()).isEqualTo(70.0);
    }

    @Test void unexpectedDatabaseFailureReturnsDocumentedSafeResponse() throws Exception {
        UUID user = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", user, "measurement-error@test.invalid");
        jdbc.execute("ALTER TABLE fashion.user_profiles RENAME TO user_profiles_contract_missing");
        try {
            var response = patch(user, "{\"heightCm\":170}");
            new OpenApiResponseContract().assertMatches(PATH, "patch", 500, response);
            assertThat(response.body()).doesNotContain("user_profiles", "SELECT");
        } finally {
            jdbc.execute("ALTER TABLE fashion.user_profiles_contract_missing RENAME TO user_profiles");
        }
    }

    private HttpResponse<String> patch(UUID user, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
                .header("Content-Type", "application/json").method("PATCH", HttpRequest.BodyPublishers.ofString(body));
        if (user != null) builder.header("Authorization", "Bearer " + TestJwtTokens.create(user, jdbc, encoder));
        try (var client = HttpClient.newHttpClient()) { return client.send(builder.build(), HttpResponse.BodyHandlers.ofString()); }
    }
}
