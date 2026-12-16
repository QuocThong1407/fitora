package vn.fitora.integration.chat;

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
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConversationHistoryIT {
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

    @Test void listsOnlyOwnedConversationsAndPagesMessagesInStableOrder() throws Exception {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        jdbc.update("INSERT INTO agent.users(id,email,password_hash) VALUES (?,?,'x'), (?,?,'x')",
                owner, owner + "@example.invalid", other, other + "@example.invalid");
        String token = TestJwtTokens.create(owner, jdbc, encoder);
        String otherToken = TestJwtTokens.create(other, jdbc, encoder);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), privateId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO agent.conversations(id,user_id,created_at) VALUES
                  (?,?,'2026-01-01T00:00:00Z'), (?,?,'2026-01-02T00:00:00Z'), (?,?,'2026-01-03T00:00:00Z')
                """, first, owner, second, owner, privateId, other);
        jdbc.update("""
                INSERT INTO agent.messages(conversation_id,role,content,created_at) VALUES
                  (?,'USER','first','2026-01-04T00:00:00Z'),
                  (?,'ASSISTANT','second','2026-01-04T00:00:00Z'),
                  (?,'USER','third','2026-01-04T00:00:00Z'),
                  (?,'SYSTEM','secret system content','2026-01-05T00:00:00Z')
                """, first, first, first, first);
        var list = get("/api/conversations?limit=1", token);
        assertThat(list.statusCode()).isEqualTo(200);
        var contract = new OpenApiResponseContract();
        contract.assertMatches("/api/conversations", "get", 200, list);
        assertThat((String) JsonPath.read(list.body(), "$.items[0].id")).isEqualTo(first.toString());
        assertThat((String) JsonPath.read(list.body(), "$.items[0].lastMessagePreview")).isEqualTo("third");
        String listCursor = JsonPath.read(list.body(), "$.nextCursor");
        var listNext = get("/api/conversations?limit=1&cursor=" + listCursor, token);
        assertThat((String) JsonPath.read(listNext.body(), "$.items[0].id")).isEqualTo(second.toString());
        assertThat((Object) JsonPath.read(listNext.body(), "$.nextCursor")).isNull();
        String path = "/api/conversations/" + first + "/messages";
        var page = get(path + "?limit=2", token);
        assertThat(page.statusCode()).isEqualTo(200);
        contract.assertMatches("/api/conversations/{conversationId}/messages", "get", 200, page);
        assertThat((String) JsonPath.read(page.body(), "$.items[0].content")).isEqualTo("second");
        assertThat((String) JsonPath.read(page.body(), "$.items[1].content")).isEqualTo("third");
        String cursor = JsonPath.read(page.body(), "$.nextCursor");
        var older = get(path + "?limit=2&cursor=" + cursor, token);
        assertThat((String) JsonPath.read(older.body(), "$.items[0].content")).isEqualTo("first");
        assertThat((Object) JsonPath.read(older.body(), "$.nextCursor")).isNull();
        assertThat(get(path, otherToken).statusCode()).isEqualTo(404);
        assertThat(get("/api/conversations/" + UUID.randomUUID() + "/messages", token).statusCode()).isEqualTo(404);
        assertThat(get(path, null).statusCode()).isEqualTo(401);
        assertThat(get(path + "?limit=0", token).statusCode()).isEqualTo(400);
        assertThat(get(path + "?cursor=invalid", token).statusCode()).isEqualTo(400);
        assertThat(get("/api/conversations/" + second + "/messages?cursor=" + cursor, token).statusCode()).isEqualTo(400);
        var empty = get("/api/conversations/" + second + "/messages", token);
        assertThat((java.util.List<?>) JsonPath.read(empty.body(), "$.items")).isEmpty();
    }
    private HttpResponse<String> get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (token != null) request.header("Authorization", "Bearer " + token);
        try (var client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
