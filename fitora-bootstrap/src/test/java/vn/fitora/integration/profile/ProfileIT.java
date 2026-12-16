// fitora-bootstrap/src/test/java/vn/fitora/integration/profile/ProfileIT.java
package vn.fitora.integration.profile;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.support.OpenApiResponseContract;
import vn.fitora.support.TestJwtTokens;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "fitora.security.dev-user-header=true")
class ProfileIT {
    private static final String PATH = "/api/users/me/profile";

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
    JwtEncoder encoder;

    @Test
    void updateKeepClearAndLeaveMeasurementsUntouched() throws Exception {
        UUID user = insertUser("profile-owner@test.invalid");
        UUID other = insertUser("profile-other@test.invalid");
        jdbc.update("INSERT INTO fashion.user_profiles(user_id, height_cm, waist_cm) VALUES (?, 165.0, 68.0)", user);
        var contract = new OpenApiResponseContract();

        var first = patch(user, "{\"gender\":\"FEMALE\",\"stylePreference\":\"  casual  \"}");
        contract.assertMatches(PATH, "patch", 200, first);
        assertThat(first.body()).contains("FEMALE", "casual");
        assertThat(column(user, "gender")).isEqualTo("FEMALE");
        assertThat(column(user, "style_preference")).isEqualTo("casual");

        contract.assertMatches(PATH, "patch", 200, patch(user, "{\"stylePreference\":\"formal\"}"));
        assertThat(column(user, "gender")).isEqualTo("FEMALE");
        assertThat(column(user, "style_preference")).isEqualTo("formal");

        contract.assertMatches(PATH, "patch", 200, patch(user, "{\"stylePreference\":null}"));
        assertThat(column(user, "gender")).isEqualTo("FEMALE");
        assertThat(column(user, "style_preference")).isNull();

        assertThat(jdbc.queryForObject("SELECT height_cm FROM fashion.user_profiles WHERE user_id=?",
                Double.class, user)).isEqualTo(165.0);
        assertThat(jdbc.queryForObject("SELECT waist_cm FROM fashion.user_profiles WHERE user_id=?",
                Double.class, user)).isEqualTo(68.0);

        contract.assertMatches(PATH, "patch", 200, patch(other, "{\"gender\":\"MALE\"}"));
        assertThat(column(other, "gender")).isEqualTo("MALE");
        assertThat(column(user, "gender")).isEqualTo("FEMALE");
    }

    @Test
    void invalidBodiesReturn400() throws Exception {
        UUID user = insertUser("profile-invalid@test.invalid");
        var contract = new OpenApiResponseContract();
        for (String invalid : new String[] { "{}", "[]", "{bad",
                "{\"gender\":\"UNISEX\"}", "{\"gender\":\"male\"}", "{\"gender\":1}",
                "{\"stylePreference\":\"\"}", "{\"stylePreference\":\"   \"}", "{\"stylePreference\":5}",
                "{\"stylePreference\":\"" + "a".repeat(201) + "\"}",
                "{\"userId\":\"" + user + "\"}",
                "{\"gender\":\"MALE\",\"gender\":\"FEMALE\"}", "{\"gender\":\"MALE\"} {}" }) {
            contract.assertMatches(PATH, "patch", 400, patch(user, invalid));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fashion.user_profiles WHERE user_id=?",
                Integer.class, user)).isZero();
    }

    @Test
    void missingOrUnknownTokenReturns401() throws Exception {
        var contract = new OpenApiResponseContract();
        contract.assertMatches(PATH, "patch", 401, patch(null, "{\"gender\":\"MALE\"}"));
        contract.assertMatches(PATH, "patch", 401, patch(UUID.randomUUID(), "{\"gender\":\"MALE\"}"));
    }

    @Test
    void unexpectedDatabaseFailureReturnsDocumentedSafeResponse() throws Exception {
        UUID user = insertUser("profile-error@test.invalid");
        jdbc.execute("ALTER TABLE fashion.user_profiles RENAME TO user_profiles_contract_missing");
        try {
            var response = patch(user, "{\"gender\":\"MALE\"}");
            new OpenApiResponseContract().assertMatches(PATH, "patch", 500, response);
            assertThat(response.body()).doesNotContain("user_profiles", "SELECT");
        } finally {
            jdbc.execute("ALTER TABLE fashion.user_profiles_contract_missing RENAME TO user_profiles");
        }
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x')", id, email);
        return id;
    }

    private String column(UUID user, String name) {
        return jdbc.queryForObject("SELECT " + name + " FROM fashion.user_profiles WHERE user_id=?",
                String.class, user);
    }

    private HttpResponse<String> patch(UUID user, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body));
        if (user != null) {
            builder.header("Authorization", "Bearer " + TestJwtTokens.create(user, jdbc, encoder));
        }
        try (var client = HttpClient.newHttpClient()) {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}