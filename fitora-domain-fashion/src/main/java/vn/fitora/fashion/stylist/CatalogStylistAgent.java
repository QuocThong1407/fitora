package vn.fitora.fashion.stylist;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.tool.ToolCallingModel;
import vn.fitora.core.tool.ToolFailure;
import vn.fitora.core.tool.ToolRuntime;

/** The catalog-tool path for Fashion Stylist. Product facts come from the validated tool result. */
public final class CatalogStylistAgent implements Agent {
    private final ToolRuntime tools;
    private final ToolCallingModel model;

    public CatalogStylistAgent(ToolRuntime tools, ToolCallingModel model) {
        this.tools = tools;
        this.model = model;
    }

    @Override
    public String name() {
        return FashionStylistAgent.NAME;
    }

    @Override
    public Set<String> supportedIntents() {
        return Set.of("outfit_suggestion");
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        try {
            return tools.run(name(), model, prompt(request), request.deadline(), request.runId()).map(this::catalogReply)
                    .orElseGet(() -> new AgentResponse("Bạn muốn tìm loại sản phẩm nào và ngân sách bao nhiêu?",
                            AgentResponseType.TEXT, Map.of(), Map.of()));
        } catch (ToolFailure failure) {
            return new AgentResponse("Hiện mình chưa thể tra cứu danh mục. Bạn hãy thử lại sau.",
                    AgentResponseType.TEXT, Map.of(), Map.of("error", failure.reason().name()));
        }
    }

    private static List<Message> prompt(AgentRequest request) {
        List<Message> messages = new ArrayList<>();
        messages.add(new Message(MessageRole.SYSTEM, "Chọn bộ lọc danh mục phù hợp với yêu cầu. "
                + "Chỉ đề xuất tool đã cấp. Nếu thiếu thông tin cần thiết, hãy yêu cầu làm rõ.", null));
        messages.addAll(request.context().messages());
        Message last = messages.getLast();
        if (last.role() != MessageRole.USER || !last.content().equals(request.message())) {
            messages.add(new Message(MessageRole.USER, request.message(), null));
        }
        return messages;
    }

    private AgentResponse catalogReply(Map<String, Object> result) {
        int count = ((List<?>) result.get("products")).size();
        if (count == 0) {
            return new AgentResponse("Không tìm thấy sản phẩm phù hợp với bộ lọc đã tra cứu.",
                    AgentResponseType.TEXT, result, Map.of());
        }
        return new AgentResponse("Danh mục trả về " + count + " sản phẩm phù hợp với bộ lọc đã tra cứu.",
                AgentResponseType.PRODUCT_LIST, result, Map.of());
    }
}
