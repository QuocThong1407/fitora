// fitora-domain-fashion/src/main/java/vn/fitora/fashion/visual/VisualSearchAgent.java
package vn.fitora.fashion.visual;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

/**
 * Tìm món giống ảnh người dùng gửi, chỉ trong catalog. Ảnh đã là vector khi vào
 * agent.
 */
public class VisualSearchAgent implements Agent {

    public static final String NAME = "visual-search";
    public static final String INTENT = "visual_search";

    static final int TOP_K = 5;
    // Đo trên 13 ảnh: ảnh có trong kho >= 0,416; ảnh không có trong kho <= 0,301. Chọn 0,35.
    static final double MIN_SCORE = 0.35;

    private static final String FALLBACK = "Xin lỗi, mình chưa tìm theo ảnh được lúc này. Bạn thử lại sau nhé.";

    private final ProductRetriever retriever;

    public VisualSearchAgent(ProductRetriever retriever) {
        this.retriever = retriever;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Set<String> supportedIntents() {
        return Set.of(INTENT);
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        try {
            return search(request);
        } catch (RuntimeException e) {
            return new AgentResponse(FALLBACK, AgentResponseType.TEXT, Map.of(), Map.of("error", "upstream_failure"));
        }
    }

    private AgentResponse search(AgentRequest request) {
        List<float[]> images = request.attachments();
        if (images == null || images.isEmpty()) {
            return text("Bạn hãy gửi một ảnh món đồ để mình tìm món giống trong cửa hàng nhé.");
        }

        List<RetrievedProduct> found = retriever.search(images.get(0), ProductFilter.none(), TOP_K);
        List<Map<String, Object>> items = new ArrayList<>();
        for (RetrievedProduct p : found) {
            if (p.score() < MIN_SCORE) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("productId", p.id().toString());
            item.put("name", p.name());
            item.put("category", p.category() == null ? "" : p.category());
            item.put("price", p.price());
            item.put("score", p.score());
            items.add(item);
        }
        if (items.isEmpty()) {
            return text("Mình chưa tìm thấy món nào giống ảnh này trong cửa hàng.");
        }

        StringBuilder sb = new StringBuilder("Mình tìm được ").append(items.size()).append(" món giống ảnh của bạn: ");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append("; ");
            }
            sb.append(items.get(i).get("name"));
        }
        sb.append('.');
        return new AgentResponse(sb.toString(), AgentResponseType.PRODUCT_LIST,
                Map.of("products", items), Map.of());
    }

    private static AgentResponse text(String text) {
        return new AgentResponse(text, AgentResponseType.TEXT, Map.of(), Map.of());
    }
}