// fitora-domain-fashion/src/main/java/vn/fitora/fashion/stylist/FashionStylistAgent.java
package vn.fitora.fashion.stylist;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

/**
 * Fashion Stylist: embed -> retrieve -> điền prompt -> LLM -> parse JSON ->
 * kiểm tra productId.
 */
public class FashionStylistAgent implements Agent {
    public static final String NAME = "fashion-stylist";
    static final int TOP_K = 8;
    static final int MAX_OUTFIT_ITEMS = 3;
    private static final int MAX_HISTORY = 6;
    private static final String PROMPT_PATH = "/prompts/stylist-system.txt";
    static final String FALLBACK_TEXT = "Xin lỗi, mình chưa tư vấn được lúc này. Bạn thử nói rõ hơn dịp, phong cách hoặc ngân sách nhé.";

    private final LlmClient llm;
    private final EmbeddingClient embeddings;
    private final ProductRetriever retriever;
    private final StylistProfileProvider profiles;
    private final String promptTemplate;

    public FashionStylistAgent(LlmClient llm, EmbeddingClient embeddings, ProductRetriever retriever,
            StylistProfileProvider profiles) {
        this.llm = llm;
        this.embeddings = embeddings;
        this.retriever = retriever;
        this.profiles = profiles == null ? StylistProfileProvider.NONE : profiles;
        this.promptTemplate = loadPrompt();
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Set<String> supportedIntents() {
        return Set.of("outfit_suggestion");
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        List<String> texts = userTexts(request);
        Long budget = BudgetParser.resolve(texts);
        List<RetrievedProduct> products;
        String raw;
        try {
            float[] query = embeddings.embed(request.message(), request.deadline());
            GenderOverride.Decision who = GenderOverride.resolve(texts, profiles.gender(request.userId()));
            products = retriever.search(query, new ProductFilter(who.gender(), null, budget, List.of()), TOP_K);
            raw = llm.chat(buildMessages(request, products, who), request.deadline());
        } catch (RuntimeException e) {
            return fallback(Map.of("error", "upstream_failure"));
        }

        Map<UUID, RetrievedProduct> byId = new LinkedHashMap<>();
        products.forEach(p -> byId.put(p.id(), p));
        try {
            return parse(raw, byId, budget);
        } catch (RuntimeException e) {
            return fallback(Map.of("error", "invalid_llm_output", "retrieved", products.size()));
        }
    }

    private static List<String> userTexts(AgentRequest request) {
        List<Message> history = request.context().messages().stream()
                .filter(m -> m.role() != MessageRole.SYSTEM)
                .toList();
        List<String> texts = new ArrayList<>(history.subList(Math.max(0, history.size() - MAX_HISTORY), history.size())
                .stream()
                .filter(m -> m.role() == MessageRole.USER)
                .map(Message::content)
                .toList());
        texts.add(request.message());
        return texts;
    }

    private List<Message> buildMessages(AgentRequest request, List<RetrievedProduct> products,
            GenderOverride.Decision who) {
        String profile = who.forOther()
                ? "Mua cho người khác (" + (who.gender() == Gender.MALE ? "nam" : "nữ") + "), chưa có số đo."
                : profiles.describe(request.userId());
        String system = promptTemplate
                .replace("{{profile}}", profile == null || profile.isBlank() ? "Không có thông tin." : profile)
                .replace("{{products}}", productsBlock(products));

        List<Message> messages = new ArrayList<>();
        messages.add(new Message(MessageRole.SYSTEM, system, null));

        List<Message> history = request.context().messages().stream()
                .filter(m -> m.role() != MessageRole.SYSTEM)
                .toList();
        int from = Math.max(0, history.size() - MAX_HISTORY);
        messages.addAll(history.subList(from, history.size()));

        Message last = messages.get(messages.size() - 1);
        boolean alreadyThere = last.role() == MessageRole.USER && last.content().equals(request.message());
        if (!alreadyThere) {
            messages.add(new Message(MessageRole.USER, request.message(), null));
        }
        return messages;
    }

    private static String productsBlock(List<RetrievedProduct> products) {
        if (products.isEmpty()) {
            return "(không có sản phẩm nào)";
        }
        StringBuilder sb = new StringBuilder();
        for (RetrievedProduct p : products) {
            sb.append("- id=").append(p.id())
                    .append(" | ").append(p.name())
                    .append(" | ").append(p.category())
                    .append(" | ").append(p.gender())
                    .append(" | ").append(p.price()).append(" VND")
                    .append(" | tags: ").append(String.join(", ", p.styleTags()))
                    .append(" | ").append(p.description() == null ? "" : p.description())
                    .append('\n');
        }
        return sb.toString();
    }

    private AgentResponse parse(String raw, Map<UUID, RetrievedProduct> byId, Long budget) {
        int a = raw.indexOf('{');
        int b = raw.lastIndexOf('}');
        if (a < 0 || b < a) {
            throw new IllegalArgumentException("no JSON object");
        }
        if (!(MiniJson.parse(raw.substring(a, b + 1)) instanceof Map<?, ?> root)
                || !(root.get("message") instanceof String message) || message.isBlank()) {
            throw new IllegalArgumentException("missing message");
        }

        List<Map<String, Object>> outfit = new ArrayList<>();
        Set<UUID> seen = new LinkedHashSet<>();
        int dropped = 0;
        if (root.get("outfit") instanceof List<?> items) {
            for (Object item : items) {
                RetrievedProduct product = null;
                String reason = "";
                if (item instanceof Map<?, ?> m) {
                    product = lookup(m.get("productId"), byId);
                    reason = m.get("reason") instanceof String r ? r : "";
                }
                if (product == null || outfit.size() >= MAX_OUTFIT_ITEMS || !seen.add(product.id())) {
                    dropped++;
                    continue;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("productId", product.id().toString());
                entry.put("name", product.name());
                entry.put("category", product.category());
                entry.put("price", product.price());
                entry.put("reason", reason);
                outfit.add(entry);
            }
        }
        AgentResponseType type = outfit.isEmpty() ? AgentResponseType.TEXT : AgentResponseType.PRODUCT_LIST;
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("outfit", outfit);
        String text = message;
        if (!outfit.isEmpty()) {
            long total = outfit.stream().mapToLong(e -> ((Number) e.get("price")).longValue()).sum();
            data.put("totalPrice", total);
            if (budget != null) {
                data.put("budget", budget);
                data.put("overBudget", total > budget);
                if (total > budget) {
                    text += "\n(Lưu ý: tổng outfit là " + vnd(total) + ", vượt ngân sách " + vnd(budget) + ".)";
                }
            }
        }
        return new AgentResponse(text, type,
                data,
                Map.of("agent", NAME, "retrieved", byId.size(), "droppedItems", dropped));

    }

    private static String vnd(long amount) {
        return String.format(Locale.GERMANY, "%,dđ", amount);
    }

    private static RetrievedProduct lookup(Object productId, Map<UUID, RetrievedProduct> byId) {
        if (!(productId instanceof String s)) {
            return null;
        }
        try {
            return byId.get(UUID.fromString(s.trim()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static AgentResponse fallback(Map<String, Object> extra) {
        Map<String, Object> metadata = new LinkedHashMap<>(extra);
        metadata.put("agent", NAME);
        return new AgentResponse(FALLBACK_TEXT, AgentResponseType.TEXT, Map.of("outfit", List.of()), metadata);
    }

    private static String loadPrompt() {
        try (InputStream in = FashionStylistAgent.class.getResourceAsStream(PROMPT_PATH)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + PROMPT_PATH);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + PROMPT_PATH, e);
        }
    }
}
