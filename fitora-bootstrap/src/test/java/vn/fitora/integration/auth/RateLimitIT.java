package vn.fitora.integration.auth;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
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

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "fitora.llm.provider=mock",
                "fitora.cache.enabled=false",
                "fitora.rate-limit.enabled=true",
                "fitora.rate-limit.chat.requests-per-minute=2",
                "fitora.rate-limit.auth.requests-per-minute=3"
        })
class RateLimitIT {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtEncoder encoder;
    @Autowired MeterRegistry meters;

    @Test
    void enforcesPerUserChatRateLimitAndPerIpAuthRateLimitBeforeExecution() throws Exception {
        var contract = new OpenApiResponseContract();
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, owner + "@example.invalid", other, other + "@example.invalid");
        String ownerToken = TestJwtTokens.create(owner, jdbc, encoder);
        String otherToken = TestJwtTokens.create(other, jdbc, encoder);

        try (HttpClient client = HttpClient.newHttpClient()) {
            // Unauthenticated callers still receive 401 (never 429).
            assertThat(post(client, "/api/chat", "{\"message\":\"hi\"}", null).statusCode()).isEqualTo(401);

            // Owner uses 2 chat tokens across /api/chat and /api/chat/stream.
            var first = post(client, "/api/chat", "{\"message\":\"hello 1\"}", ownerToken);
            assertThat(first.statusCode()).isEqualTo(200);
            assertThat(first.headers().firstValue("X-RateLimit-Limit")).contains("2");
            assertThat(first.headers().firstValue("X-RateLimit-Remaining")).contains("1");

            var second = post(client, "/api/chat/stream", "{\"message\":\"hello 2\"}", ownerToken);
            assertThat(second.statusCode()).isEqualTo(200);
            assertThat(second.headers().firstValue("X-RateLimit-Remaining")).contains("0");
            assertThat(second.body()).contains("completed");

            // 3rd request for owner on /api/chat is rejected with 429 before DB write.
            UUID rejectedReqId = UUID.randomUUID();
            var rejectedChat = post(client, "/api/chat",
                    "{\"message\":\"hello 3\",\"requestId\":\"" + rejectedReqId + "\"}", ownerToken);
            contract.assertMatches("/api/chat", "post", 429, rejectedChat);
            assertThat(rejectedChat.headers().firstValue("Retry-After")).isPresent();
            assertThat(JsonPath.<String>read(rejectedChat.body(), "$.code")).isEqualTo("RATE_LIMIT_EXCEEDED");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.run_requests WHERE request_id = ?",
                    Integer.class, rejectedReqId)).isZero();

            // 4th request for owner on /api/chat/stream is rejected BEFORE opening SSE stream.
            var rejectedStream = post(client, "/api/chat/stream", "{\"message\":\"hello 4\"}", ownerToken);
            contract.assertMatches("/api/chat/stream", "post", 429, rejectedStream);
            assertThat(rejectedStream.headers().firstValue("Content-Type").orElse(""))
                    .startsWith("application/problem+json");

            // Another authenticated user has an independent bucket and succeeds.
            var otherChat = post(client, "/api/chat", "{\"message\":\"other user\"}", otherToken);
            assertThat(otherChat.statusCode()).isEqualTo(200);

            // Per-IP auth rate limit (limit=3 across login & register).
            for (int i = 0; i < 3; i++) {
                var login = post(client, "/api/auth/login",
                        "{\"email\":\"missing@example.invalid\",\"password\":\"password-123\"}", null);
                assertThat(login.statusCode()).isEqualTo(401);
            }
            var limitedLogin = post(client, "/api/auth/login",
                    "{\"email\":\"missing@example.invalid\",\"password\":\"password-123\"}", null);
            contract.assertMatches("/api/auth/login", "post", 429, limitedLogin);
            assertThat(limitedLogin.headers().firstValue("Retry-After")).isPresent();

            assertThat(meters.counter("fitora.ratelimit.rejected", "scope", "chat").count()).isEqualTo(2.0);
            assertThat(meters.counter("fitora.ratelimit.rejected", "scope", "auth").count()).isEqualTo(1.0);
        }
    }

    private HttpResponse<String> post(HttpClient client, String path, String body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
