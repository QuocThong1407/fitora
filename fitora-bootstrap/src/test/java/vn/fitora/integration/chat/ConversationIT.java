package vn.fitora.integration.chat;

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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import vn.fitora.support.TestJwtTokens;
import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"fitora.security.dev-user-header=true", "fitora.llm.provider=mock"})
class ConversationIT {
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

    @Test void persistsTurnsRejectsOtherUsersAndRequiresExistingUser() throws Exception {
        UUID owner = UUID.randomUUID(), stranger = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, "owner@conversation.test", stranger, "other@conversation.test");
        var first = send(owner, "{\"message\":\"Gợi ý phối đồ\"}");
        assertThat(first.statusCode()).isEqualTo(200);
        String session = JsonPath.read(first.body(), "$.sessionId");
        assertThat(JsonPath.<String>read(first.body(), "$.agent")).isEqualTo("fashion-stylist");
        var second = send(owner, "{\"sessionId\":\"" + session + "\",\"message\":\"Dưới 300 nghìn\"}");
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<String>read(second.body(), "$.agent")).isEqualTo("fashion-stylist");
        assertThat(send(stranger, "{\"sessionId\":\"" + session + "\",\"message\":\"hello\"}").statusCode()).isEqualTo(404);
        assertThat(send(UUID.randomUUID(), "{\"message\":\"hello\"}").statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM agent.messages WHERE conversation_id = ?", Integer.class,
                UUID.fromString(session))).isEqualTo(4);
    }

    private HttpResponse<String> send(UUID user, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/chat"))
                .header("Content-Type", "application/json; charset=utf-8").header("Authorization", "Bearer " + TestJwtTokens.create(user, jdbc, encoder))
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
