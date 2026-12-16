package vn.fitora.integration.auth;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import java.time.Instant;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.support.OpenApiResponseContract;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthIT {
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

    @Test void registrationLoginRotationLogoutAndIdentityIsolation() throws Exception {
        var contract = new OpenApiResponseContract();
        String email = UUID.randomUUID() + "@example.invalid";
        String request = "{\"email\":\"" + email + "\",\"password\":\"safe-password-123\"}";
        var registered = post("/api/auth/register", request, null);
        assertThat(registered.statusCode()).isEqualTo(201);
        contract.assertMatches("/api/auth/register", "post", 201, registered);
        assertThat(registered.headers().firstValue("Cache-Control")).hasValueSatisfying(s -> assertThat(s).contains("no-store"));
        String access = JsonPath.read(registered.body(), "$.accessToken");
        String refresh = JsonPath.read(registered.body(), "$.refreshToken");
        assertThat(jdbc.queryForObject("SELECT password_hash FROM agent.users WHERE email = ?", String.class, email))
                .doesNotContain("safe-password-123");
        assertThat(jdbc.queryForObject("SELECT s.refresh_token_hash FROM agent.auth_sessions s JOIN agent.users u ON u.id=s.user_id WHERE u.email=?", String.class, email))
                .doesNotContain(refresh);
        assertThat(patch(access).statusCode()).isEqualTo(200);
        contract.assertMatches("/api/auth/register", "post", 409, post("/api/auth/register", request, null));
        contract.assertMatches("/api/auth/login", "post", 401,
                post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"wrong-password\"}", null));

        var secondLogin = post("/api/auth/login", request, null);
        assertThat(secondLogin.statusCode()).isEqualTo(200);
        contract.assertMatches("/api/auth/login", "post", 200, secondLogin);
        String secondAccess = JsonPath.read(secondLogin.body(), "$.accessToken");
        assertThat(patch(secondAccess.substring(0, secondAccess.length() - 4) + "xxxx").statusCode()).isEqualTo(401);
        var rotated = post("/api/auth/refresh", "{\"refreshToken\":\"" + refresh + "\"}", null);
        assertThat(rotated.statusCode()).isEqualTo(200);
        contract.assertMatches("/api/auth/refresh", "post", 200, rotated);
        String newRefresh = JsonPath.read(rotated.body(), "$.refreshToken");
        String newAccess = JsonPath.read(rotated.body(), "$.accessToken");
        assertThat(newRefresh).isNotEqualTo(refresh);
        contract.assertMatches("/api/auth/refresh", "post", 401,
                post("/api/auth/refresh", "{\"refreshToken\":\"" + refresh + "\"}", null));
        contract.assertMatches("/api/auth/logout", "post", 204,
                post("/api/auth/logout", "{\"refreshToken\":\"" + newRefresh + "\"}", null));
        assertThat(patch(newAccess).statusCode()).isEqualTo(401);
        assertThat(patch(access).statusCode()).isEqualTo(401);
        assertThat(patch(secondAccess).statusCode()).isEqualTo(200);
        assertThat(post("/api/auth/refresh", "{\"refreshToken\":\"" + newRefresh + "\"}", null).statusCode()).isEqualTo(401);
        assertThat(patch(access + "x").statusCode()).isEqualTo(401);
        var headerOnly = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat"))
                .header("X-User-Id", UUID.randomUUID().toString()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"message\":\"hi\"}")).build();
        try (var client = HttpClient.newHttpClient()) {
            assertThat(client.send(headerOnly, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        }
    }

    @Test void rejectsInvalidPasswordsAndNormalizesEmail() throws Exception {
        var contract = new OpenApiResponseContract();
        String address = UUID.randomUUID() + "@example.invalid";
        contract.assertMatches("/api/auth/register", "post", 400,
                post("/api/auth/register", "{\"email\":\"" + address + "\",\"password\":\"short\"}", null));
        contract.assertMatches("/api/auth/register", "post", 400,
                post("/api/auth/register", "{\"email\":\"" + address + "\",\"password\":\"" + "é".repeat(37) + "\"}", null));
        var created = post("/api/auth/register", "{\"email\":\"" + address.toUpperCase(java.util.Locale.ROOT)
                + "\",\"password\":\"password-123\"}", null);
        contract.assertMatches("/api/auth/register", "post", 201, created);
        assertThat(post("/api/auth/login", "{\"email\":\"" + address + "\",\"password\":\"password-123\"}", null).statusCode()).isEqualTo(200);
        assertThat(post("/api/auth/register", "{\"email\":\"" + address + "\",\"password\":\"password-123\"}", null).statusCode()).isEqualTo(409);
    }

    @Test void protectedAccessRejectsExpiredOrMalformedClaimsAndEnforcesOwnership() throws Exception {
        String email1 = UUID.randomUUID() + "@example.invalid", email2 = UUID.randomUUID() + "@example.invalid";
        var first = post("/api/auth/register", "{\"email\":\"" + email1 + "\",\"password\":\"password-123\"}", null);
        var second = post("/api/auth/register", "{\"email\":\"" + email2 + "\",\"password\":\"password-123\"}", null);
        String one = JsonPath.read(first.body(), "$.accessToken"), two = JsonPath.read(second.body(), "$.accessToken");
        var chat = post("/api/chat", "{\"message\":\"Gợi ý phối đồ\"}", one);
        assertThat(chat.statusCode()).isEqualTo(200);
        String session = JsonPath.read(chat.body(), "$.sessionId");
        assertThat(post("/api/chat", "{\"sessionId\":\"" + session + "\",\"message\":\"hello\"}", two).statusCode())
                .isEqualTo(404);
        UUID user = jdbc.queryForObject("SELECT id FROM agent.users WHERE email=?", UUID.class, email1);
        UUID sid = jdbc.queryForObject("SELECT id FROM agent.auth_sessions WHERE user_id=?", UUID.class, user);
        Instant now = Instant.now();
        var expired = JwtClaimsSet.builder().issuer("fitora").subject(user.toString()).claim("sid", sid.toString())
                .issuedAt(now.minusSeconds(120)).expiresAt(now.minusSeconds(1)).build();
        var noSid = JwtClaimsSet.builder().issuer("fitora").subject(user.toString())
                .issuedAt(now).expiresAt(now.plusSeconds(900)).build();
        assertThat(patch(sign(expired)).statusCode()).isEqualTo(401);
        assertThat(patch(sign(noSid)).statusCode()).isEqualTo(401);
    }

    private String sign(JwtClaimsSet claims) {
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private HttpResponse<String> patch(String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/users/me/measurements"))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"heightCm\":170}" )).build();
        try (var client = HttpClient.newHttpClient()) { return client.send(request, HttpResponse.BodyHandlers.ofString()); }
    }
    private HttpResponse<String> post(String path, String body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        try (var client = HttpClient.newHttpClient()) { return client.send(builder.build(), HttpResponse.BodyHandlers.ofString()); }
    }
}
