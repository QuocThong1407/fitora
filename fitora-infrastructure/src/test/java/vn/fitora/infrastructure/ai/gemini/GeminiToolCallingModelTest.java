package vn.fitora.infrastructure.ai.gemini;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.core.execution.RunDeadlineExceededException;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.core.tool.ToolFailure;
import vn.fitora.core.tool.ToolRuntime;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.CatalogSearchTool;
import vn.fitora.fashion.catalog.Product;
import vn.fitora.fashion.stylist.CatalogStylistAgent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeminiToolCallingModelTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final List<Message> MESSAGES = List.of(
            new Message(MessageRole.SYSTEM, "Choose a catalog filter", null),
            new Message(MessageRole.ASSISTANT, "What kind of clothes?", null),
            new Message(MessageRole.USER, "A shirt", null));
    private static final String VALID_PROPOSAL = """
            {"functionCall":{"name":"search_catalog","args":{"type":"shirt","maxPrice":200000}}}
            """;

    private final ConcurrentLinkedQueue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<Request> requests = new ConcurrentLinkedQueue<>();
    private final AtomicInteger lookups = new AtomicInteger();
    private final AtomicInteger observedAttempts = new AtomicInteger();
    private final CatalogSearchTool tool = new CatalogSearchTool(new CatalogSearch((query, offset, limit) -> {
        lookups.incrementAndGet();
        assertThat(query).isEqualTo(new CatalogSearch.Query("shirt", 200_000, 1));
        return List.of(new Product("SHIRT-1", "Office shirt", "shirt", 200_000, true));
    }));
    private final ToolRuntime runtime = new ToolRuntime(List.of(tool), Map.of("fashion-stylist", Set.of("search_catalog")),
            (runId, name, outcome, duration) -> observedAttempts.incrementAndGet());
    private final JsonMapper mapper = JsonMapper.builder().build();
    private HttpServer server;
    private String baseUrl;
    private ToolCallingModel model;

    @BeforeEach
    void startGemini() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/test:generateContent", exchange -> {
            try (exchange) {
                requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getRawQuery(),
                        exchange.getRequestHeaders().getFirst("x-goog-api-key"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                Reply reply = replies.poll();
                if (reply == null) {
                    exchange.sendResponseHeaders(500, -1);
                    return;
                }
                byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.getResponseHeaders().set("Retry-After", "0");
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta";
        model = new GeminiToolCallingModel(GeminiHttp.create(baseUrl, "test-key"), "test");
    }

    @AfterEach
    void stopGemini() {
        server.stop(0);
    }

    @Test
    void declaresCatalogSchemaAndMapsOneNativeProposal() {
        respond(candidate("STOP", """
                {"thought":true,"text":"internal thought"},
                {"functionCall":{"name":"search_catalog","args":{"type":"shirt","maxPrice":200000}},
                 "thoughtSignature":"opaque-signature"}
                """));
        assertThat(choose()).contains(new ToolCall("search_catalog", Map.of("type", "shirt", "maxPrice", 200_000)));
        assertThat(requests).hasSize(1);
        Request request = requests.element();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.query()).isNull();
        assertThat(request.apiKey()).isEqualTo("test-key");
        JsonNode body = mapper.readTree(request.body());
        assertThat(body.at("/systemInstruction/parts/0/text").asString()).isEqualTo("Choose a catalog filter");
        assertThat(body.at("/contents/0/role").asString()).isEqualTo("model");
        assertThat(body.at("/contents/1/role").asString()).isEqualTo("user");
        assertThat(body.at("/toolConfig/functionCallingConfig/mode").asString()).isEqualTo("AUTO");
        assertThat(body.at("/generationConfig/candidateCount").asInt()).isOne();
        JsonNode declarations = body.at("/tools/0/functionDeclarations");
        assertThat(declarations.size()).isOne();
        assertThat(declarations.at("/0/name").asString()).isEqualTo("search_catalog");
        JsonNode schema = declarations.at("/0/parametersJsonSchema");
        assertThat(schema.at("/properties/type/type").asString()).isEqualTo("string");
        assertThat(schema.at("/properties/maxPrice/type").asString()).isEqualTo("integer");
        assertThat(schema.at("/properties/maxPrice/minimum").asInt()).isZero();
        assertThat(schema.at("/additionalProperties").asBoolean()).isFalse();
    }

    @Test
    void acceptsCompletedTextAsNoProposalAndOmittedArgsAsAnEmptyObject() {
        respond(candidate("STOP", "{\"text\":\"Which type of product?\"}"));
        respond(candidate("STOP", "{\"functionCall\":{\"name\":\"search_catalog\"}}"));
        assertThat(choose()).isEmpty();
        assertThat(choose()).contains(new ToolCall("search_catalog", Map.of()));
    }

    @Test
    void coreRejectsUnknownToolsAndInvalidCatalogArgumentsBeforeLookup() {
        respond(candidate("STOP", "{\"functionCall\":{\"name\":\"unknown\",\"args\":{}}}"));
        assertThatThrownBy(this::runCatalog)
                .isInstanceOfSatisfying(ToolFailure.class,
                        failure -> assertThat(failure.reason()).isEqualTo(ToolFailure.Reason.UNKNOWN_TOOL));

        respond(candidate("STOP", """
                {"functionCall":{"name":"search_catalog","args":{"type":"shirt","maxPrice":200000.000000000000001}}}
                """));
        assertThatThrownBy(this::runCatalog)
                .isInstanceOfSatisfying(ToolFailure.class,
                        failure -> assertThat(failure.reason()).isEqualTo(ToolFailure.Reason.INVALID_INPUT));
        assertThat(lookups).hasValue(0);
        assertThat(requests).hasSize(2);
    }

    @Test
    void rejectsTheEntireTurnWhenGeminiProposesMoreThanOneCall() {
        respond(candidate("STOP", VALID_PROPOSAL + "," + VALID_PROPOSAL));
        assertInvalidResponse(this::runCatalog);
        assertThat(lookups).hasValue(0);
        assertThat(requests).hasSize(1);
    }

    @Test
    void rejectsMalformedOrIncompleteResponsesWithoutExposingTheirContents() {
        for (String response : List.of(
                "raw-private-payload",
                "{\"promptFeedback\":{\"blockReason\":\"SAFETY\"}}",
                candidate("STOP", "{\"functionCall\":{\"name\":\"search_catalog\",\"args\":[]}}"),
                candidate("STOP", "{\"functionCall\":{\"name\":\"raw-private-payload\",\"name\":\"search_catalog\"}}"),
                candidate("STOP", "{\"thought\":true,\"text\":\"raw-private-payload\"}"),
                candidate("MALFORMED_FUNCTION_CALL", "{\"text\":\"raw-private-payload\"}"),
                candidate("MAX_TOKENS", VALID_PROPOSAL))) {
            respond(response);
            assertInvalidResponse(this::runCatalog);
        }
        assertThat(lookups).hasValue(0);
        assertThat(requests).hasSize(7);
    }

    @Test
    void preservesCoreRetryPolicyAndExecutesCatalogOnceAfterHttp503() {
        replies.add(new Reply(503, "{\"error\":\"raw-private-payload\"}"));
        respond(candidate("STOP", """
                {"functionCall":{"name":"search_catalog","args":{"type":"shirt","maxPrice":200000.0}}}
                """));
        assertThat(runCatalog()).isPresent();
        assertThat(requests).hasSize(2);
        assertThat(lookups).hasValue(1);
        assertThat(observedAttempts).hasValue(1);

        replies.add(new Reply(401, "{\"error\":\"raw-private-payload\"}"));
        assertThatThrownBy(this::runCatalog).isInstanceOf(IllegalStateException.class)
                .hasMessage("Gemini API error: HTTP 401").hasNoCause();
        assertThat(requests).hasSize(3);
        assertThat(lookups).hasValue(1);
        assertThat(observedAttempts).hasValue(1);
    }

    @Test
    void sendsValidatedCatalogResultAndUsesOnlyTheSelectedCatalogProductInTheReply() {
        String signedParts = """
                {"thought":true,"text":"internal thought"},
                {"functionCall":{"name":"search_catalog","id":"call-1","args":{"type":"shirt","maxPrice":200000}},
                 "thoughtSignature":"opaque-signature"}
                """;
        respond(candidate("STOP", signedParts));
        replies.add(new Reply(503, "{}"));
        respond(candidate("STOP", "{\"thought\":true,\"text\":\"internal\"},{\"text\":\"SHIRT-1\"}"));

        var reply = stylistReply();

        assertThat(reply.text()).contains("Gợi ý: Office shirt (200000 VND, còn hàng).")
                .doesNotContain("internal", "opaque-signature");
        assertThat(lookups).hasValue(1);
        assertThat(observedAttempts).hasValue(1);
        var sent = List.copyOf(requests);
        assertThat(sent).hasSize(3);
        JsonNode followUp = mapper.readTree(sent.get(1).body());
        assertThat(mapper.readTree(sent.get(2).body())).isEqualTo(followUp);
        assertThat(followUp.at("/toolConfig/functionCallingConfig/mode").asString()).isEqualTo("NONE");
        assertThat(followUp.at("/contents/1")).isEqualTo(
                mapper.readTree(candidate("STOP", signedParts)).at("/candidates/0/content"));
        assertThat(followUp.at("/contents/2/role").asString()).isEqualTo("user");
        assertThat(followUp.at("/contents/2/parts").size()).isOne();
        JsonNode result = followUp.at("/contents/2/parts/0/functionResponse");
        assertThat(result.path("id").asString()).isEqualTo("call-1");
        assertThat(result.path("name").asString()).isEqualTo("search_catalog");
        assertThat(result.at("/response/products/0/code").asString()).isEqualTo("SHIRT-1");
        assertThat(result.at("/response/products/0/priceVnd").asInt()).isEqualTo(200_000);
        assertThat(result.at("/response/products/0/inStock").asBoolean()).isTrue();
    }

    @Test
    void neverExecutesAnotherToolRequestedInTheFinalReply() {
        respond(candidate("STOP", VALID_PROPOSAL));
        respond(candidate("STOP", VALID_PROPOSAL));
        assertInvalidResponse(this::stylistReply);
        assertThat(requests).hasSize(2);
        assertThat(lookups).hasValue(1);
    }

    @Test
    void ignoresAnUnknownProductCodeAndNeverExposesGeneratedClaims() {
        respond(candidate("STOP", VALID_PROPOSAL));
        respond(candidate("STOP", "{\"text\":\"FAKE-1, giá 1 VND\"}"));
        var reply = stylistReply();
        assertThat(reply.text()).isEqualTo("Danh mục trả về 1 sản phẩm phù hợp với bộ lọc đã tra cứu.");
        assertThat(reply.data().get("products")).isEqualTo(List.of(Map.of("code", "SHIRT-1",
                "name", "Office shirt", "type", "shirt", "priceVnd", 200_000, "inStock", true)));
        assertThat(lookups).hasValue(1);
    }

    @Test
    void usesTheSharedCircuitBreakerAndRefusesAnExpiredTransportBudget() {
        assertThatThrownBy(() -> model.chooseTool(MESSAGES, List.of(tool.definition()), Duration.ZERO))
                .isInstanceOf(RunDeadlineExceededException.class);
        assertThat(requests).isEmpty();

        GeminiHttp http = GeminiHttp.create(baseUrl, "test-key");
        GeminiLlmClient chat = new GeminiLlmClient(http, "test");
        ToolCallingModel sharedModel = new GeminiToolCallingModel(http, "test");
        for (int attempt = 0; attempt < 5; attempt++) {
            replies.add(new Reply(500, "{}"));
            assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini API error: HTTP 500");
        }
        assertThatThrownBy(() -> sharedModel.chooseTool(MESSAGES, List.of(tool.definition()), TIMEOUT))
                .hasMessage("Gemini temporarily unavailable");
        assertThat(requests).hasSize(5);
    }

    @Test
    void wiresTheGeminiModelOnlyWhenGeminiAndCatalogToolAreEnabled() {
        var context = new ApplicationContextRunner().withUserConfiguration(GeminiAiConfiguration.class)
                .withPropertyValues("fitora.llm.gemini.base-url=" + baseUrl,
                        "fitora.llm.gemini.api-key=test-key", "fitora.llm.gemini.model=test",
                        "fitora.llm.gemini.embedding-model=test-embedding");
        context.withPropertyValues("fitora.llm.provider=gemini").run(application -> {
            assertThat(application).hasNotFailed().doesNotHaveBean(ToolCallingModel.class);
        });
        context.withPropertyValues("fitora.llm.provider=mock", "fitora.tools.catalog.enabled=true").run(application -> {
            assertThat(application).hasNotFailed().doesNotHaveBean(ToolCallingModel.class);
        });
        context.withPropertyValues("fitora.llm.provider=gemini", "fitora.tools.catalog.enabled=true").run(application -> {
            assertThat(application).hasNotFailed().hasSingleBean(ToolCallingModel.class);
            respond(candidate("STOP", VALID_PROPOSAL));
            assertThat(application.getBean(ToolCallingModel.class).chooseTool(
                    MESSAGES, List.of(tool.definition()), TIMEOUT)).isPresent();
        });
        assertThat(requests).hasSize(1);
    }

    private Optional<ToolCall> choose() {
        return model.chooseTool(MESSAGES, List.of(tool.definition()), TIMEOUT);
    }

    private Optional<Map<String, Object>> runCatalog() {
        return runtime.run("fashion-stylist", model, MESSAGES, RunDeadline.after(TIMEOUT));
    }

    private AgentResponse stylistReply() {
        return new CatalogStylistAgent(runtime, model).handle(new AgentRequest(
                UUID.randomUUID(), UUID.randomUUID(), "A shirt", null, List.of(), RunDeadline.after(TIMEOUT)));
    }

    private void respond(String response) {
        replies.add(new Reply(200, response));
    }

    private static void assertInvalidResponse(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(IllegalStateException.class)
                .hasMessage("Invalid Gemini tool response").hasNoCause();
    }

    private static String candidate(String finishReason, String parts) {
        return """
                {"candidates":[{"finishReason":"%s","content":{"role":"model","parts":[%s]}}]}
                """.formatted(finishReason, parts);
    }

    private record Reply(int status, String body) { }
    private record Request(String method, String query, String apiKey, String body) { }
}
