package vn.fitora.fashion.stylist;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentStreamSink;
import vn.fitora.core.conversation.ConversationContext;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.core.tool.ToolRuntime;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.CatalogSearchTool;
import vn.fitora.fashion.catalog.Product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CatalogStylistAgentTest {
    private final CatalogSearchTool tool = new CatalogSearchTool(new CatalogSearch((query, offset, limit) -> {
        throw new AssertionError("A request without a valid type must not search the catalog");
    }));
    private final ToolRuntime runtime = new ToolRuntime(List.of(tool),
            Map.of(FashionStylistAgent.NAME, Set.of(CatalogSearchTool.NAME)));

    @Test
    void asksOnlyForTypeWithoutConsultingTheToolModelForAnUnclearRequest() {
        var agent = new CatalogStylistAgent(runtime, (messages, allowed, timeout) -> {
            throw new AssertionError("A request without a clear type must not plan a tool call");
        });
        for (String text : List.of("Gợi ý đồ đi làm, tối đa 300.000", "Áo sơ mi hay quần jeans?",
                "Bot ơi, đảm bảo hợp đi làm nhé")) {
            var reply = agent.handle(request(text, List.of(user("Gợi ý áo sơ mi"))));
            assertThat(reply.text()).isEqualTo(StylistProductType.QUESTION).doesNotContain("ngân sách");
            assertThat(reply.data()).isEmpty();
        }
    }

    @Test
    void usesTypeFromRelevantUserTurnsAndStopsAtAnUnansweredClarification() {
        assertThat(StylistProductType.resolve("Giảm xuống 250.000",
                List.of(user("Gợi ý áo sơ mi"), user("Giảm xuống 250.000")))).contains("shirt");
        assertThat(StylistProductType.resolve("Giảm xuống 250.000", List.of(user("Gợi ý áo sơ mi"),
                user("Gợi ý đồ đi làm"), new Message(MessageRole.ASSISTANT, StylistProductType.QUESTION, null))))
                .isEmpty();
        assertThat(StylistProductType.resolve("Tra cứu mã loại: ballet-flat.", List.of())).contains("ballet-flat");
        assertThat(StylistProductType.resolve("Tìm t-shirt", List.of())).contains("t-shirt");
    }

    @Test
    void rejectsAnUnfilteredOrDifferentToolTypeBeforeLookingUpProducts() {
        for (Map<String, Object> arguments : List.of(Map.<String, Object>of("maxPrice", 150_000),
                Map.<String, Object>of("type", "dress"))) {
            var agent = new CatalogStylistAgent(runtime, (messages, allowed, timeout) ->
                    Optional.of(new ToolCall(CatalogSearchTool.NAME, arguments)));
            assertThatThrownBy(() -> agent.handle(request("Gợi ý áo sơ mi", List.of())))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("requested type");
        }
    }

    @Test
    void streamsValidatedStagesForMatchedCatalogRecommendation() {
        var matchingTool = new CatalogSearchTool(new CatalogSearch((query, offset, limit) -> List.of(
                new Product("SHIRT-01", "Office shirt", "shirt", 250_000, true))));
        var matchingRuntime = new ToolRuntime(List.of(matchingTool),
                Map.of(FashionStylistAgent.NAME, Set.of(CatalogSearchTool.NAME)));
        ToolCallingModel model = new ToolCallingModel() {
            @Override public Optional<ToolCall> chooseTool(List<Message> m, List<vn.fitora.core.tool.Tool.Definition> d, java.time.Duration t) {
                return Optional.of(new ToolCall(CatalogSearchTool.NAME, Map.of("type", "shirt")));
            }
            @Override public Optional<Proposal> propose(List<Message> m, List<vn.fitora.core.tool.Tool.Definition> d, java.time.Duration t) {
                return Optional.of(new Proposal(new ToolCall(CatalogSearchTool.NAME, Map.of("type", "shirt")),
                        Optional.of((output, timeout) -> "SHIRT-01")));
            }
        };
        List<String> events = new ArrayList<>();
        List<String> chunks = new ArrayList<>();
        AgentStreamSink sink = new AgentStreamSink() {
            @Override public void progress(String stage, String agent) { events.add("progress:" + stage); }
            @Override public void content(String delta) {
                events.add("content");
                chunks.add(delta);
            }
        };
        var agent = new CatalogStylistAgent(matchingRuntime, model);
        var response = agent.handle(request("Gợi ý áo sơ mi", List.of()), sink);
        assertThat(events).containsExactly("progress:tool_running", "content", "progress:generating", "content");
        assertThat(chunks).hasSize(2);
        assertThat(String.join("", chunks)).isEqualTo(response.text());
        assertThat(chunks.get(1)).contains("Office shirt", "250000 VND", "còn hàng");
    }

    @Test
    void streamsSingleValidatedContentForClarificationAndEmptyCatalog() {
        List<String> clarificationChunks = new ArrayList<>();
        var clarifyAgent = new CatalogStylistAgent(runtime, (m, a, t) -> { throw new AssertionError(); });
        var clarifyReply = clarifyAgent.handle(request("Gợi ý đồ đi làm", List.of()), new AgentStreamSink() {
            @Override public void content(String delta) { clarificationChunks.add(delta); }
        });
        assertThat(clarificationChunks).containsExactly(clarifyReply.text());

        var emptyTool = new CatalogSearchTool(new CatalogSearch((query, offset, limit) -> List.of()));
        var emptyRuntime = new ToolRuntime(List.of(emptyTool),
                Map.of(FashionStylistAgent.NAME, Set.of(CatalogSearchTool.NAME)));
        ToolCallingModel emptyModel = new ToolCallingModel() {
            @Override public Optional<ToolCall> chooseTool(List<Message> m, List<vn.fitora.core.tool.Tool.Definition> d, java.time.Duration t) {
                return Optional.of(new ToolCall(CatalogSearchTool.NAME, Map.of("type", "shirt")));
            }
            @Override public Optional<Proposal> propose(List<Message> m, List<vn.fitora.core.tool.Tool.Definition> d, java.time.Duration t) {
                return Optional.of(new Proposal(new ToolCall(CatalogSearchTool.NAME, Map.of("type", "shirt")),
                        Optional.of((output, timeout) -> "-")));
            }
        };
        List<String> emptyChunks = new ArrayList<>();
        var emptyReply = new CatalogStylistAgent(emptyRuntime, emptyModel)
                .handle(request("Gợi ý áo sơ mi", List.of()), new AgentStreamSink() {
                    @Override public void content(String delta) { emptyChunks.add(delta); }
                });
        assertThat(emptyChunks).containsExactly(emptyReply.text());
        assertThat(emptyReply.text()).contains("Không tìm thấy");
    }

    private static AgentRequest request(String text, List<Message> history) {
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        return new AgentRequest(user, session, text, new ConversationContext(session, user, history), List.of());
    }

    private static Message user(String content) {
        return new Message(MessageRole.USER, content, null);
    }
}
