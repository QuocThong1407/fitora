package vn.fitora.fashion.stylist;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.conversation.ConversationContext;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.tool.ToolCall;
import vn.fitora.core.tool.ToolRuntime;
import vn.fitora.fashion.catalog.CatalogSearch;
import vn.fitora.fashion.catalog.CatalogSearchTool;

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

    private static AgentRequest request(String text, List<Message> history) {
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        return new AgentRequest(user, session, text, new ConversationContext(session, user, history), List.of());
    }

    private static Message user(String content) {
        return new Message(MessageRole.USER, content, null);
    }
}
