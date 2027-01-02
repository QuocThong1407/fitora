package vn.fitora.infrastructure.ai.gemini;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.provider.LlmUsage;
import vn.fitora.core.tool.Tool;

import static org.assertj.core.api.Assertions.assertThat;

class GeminiUsageTrackingTest {
    private static final List<Message> MESSAGES = List.of(new Message(MessageRole.USER, "hello", null));

    private final ConcurrentLinkedQueue<String> replies = new ConcurrentLinkedQueue<>();
    private final List<LlmUsage> recorded = new CopyOnWriteArrayList<>();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/test:generateContent", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                String body = replies.poll();
                if (body == null) {
                    exchange.sendResponseHeaders(500, -1);
                    return;
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void reportsChatUsageMetadataFields() {
        replies.add("""
                {
                  "candidates":[{"content":{"parts":[{"text":"hi"}]}}],
                  "usageMetadata":{
                    "promptTokenCount":120,
                    "candidatesTokenCount":30,
                    "thoughtsTokenCount":10,
                    "cachedContentTokenCount":40,
                    "totalTokenCount":160
                  }
                }
                """);
        var client = new GeminiLlmClient(GeminiHttp.create(baseUrl, "key"), "test", recorded::add);
        assertThat(client.chatAttempt(MESSAGES, Duration.ofSeconds(5))).isEqualTo("hi");
        assertThat(recorded).containsExactly(
                new LlmUsage("gemini", "test", "chat", 120L, 30L, 10L, 40L, 160L));
    }

    @Test
    void reportsUsageAcrossToolProposeAndCompleteSteps() {
        replies.add("""
                {
                  "candidates":[{
                    "finishReason":"STOP",
                    "content":{"parts":[{"functionCall":{"name":"search_catalog","args":{"type":"shirt"}}}]}
                  }],
                  "usageMetadata":{
                    "promptTokenCount":100,
                    "toolUsePromptTokenCount":25,
                    "candidatesTokenCount":12,
                    "totalTokenCount":137
                  }
                }
                """);
        replies.add("""
                {
                  "candidates":[{
                    "finishReason":"STOP",
                    "content":{"parts":[{"text":"Found a shirt."}]}
                  }],
                  "usageMetadata":{
                    "promptTokenCount":200,
                    "candidatesTokenCount":18,
                    "thoughtsTokenCount":5,
                    "totalTokenCount":223
                  }
                }
                """);
        var model = new GeminiToolCallingModel(GeminiHttp.create(baseUrl, "key"), "test", recorded::add);
        var toolDef = new Tool.Definition("search_catalog", "Search catalog",
                Map.of("type", "object", "properties", Map.of()));
        var proposal = model.propose(MESSAGES, List.of(toolDef), Duration.ofSeconds(5)).orElseThrow();
        String finalText = proposal.followUp().orElseThrow()
                .reply(Map.of("items", List.of()), Duration.ofSeconds(5));

        assertThat(finalText).isEqualTo("Found a shirt.");
        assertThat(recorded).containsExactly(
                new LlmUsage("gemini", "test", "tool_propose", 125L, 12L, 0L, 0L, 137L),
                new LlmUsage("gemini", "test", "tool_complete", 200L, 18L, 5L, 0L, 223L));
    }

    @Test
    void ignoresMissingMetadataAndIsolatesObserverFailure() {
        replies.add("""
                {"candidates":[{"content":{"parts":[{"text":"no-meta"}]}}]}
                """);
        replies.add("""
                {
                  "candidates":[{"content":{"parts":[{"text":"still-ok"}]}}],
                  "usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":5,"totalTokenCount":15}
                }
                """);
        var noMetaClient = new GeminiLlmClient(GeminiHttp.create(baseUrl, "key"), "test", recorded::add);
        assertThat(noMetaClient.chatAttempt(MESSAGES, Duration.ofSeconds(5))).isEqualTo("no-meta");
        assertThat(recorded).isEmpty();

        var throwingClient = new GeminiLlmClient(GeminiHttp.create(baseUrl, "key"), "test", usage -> {
            throw new IllegalStateException("observer boom");
        });
        assertThat(throwingClient.chatAttempt(MESSAGES, Duration.ofSeconds(5))).isEqualTo("still-ok");
    }
}
