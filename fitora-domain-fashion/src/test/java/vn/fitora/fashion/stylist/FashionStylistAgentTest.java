// fitora-domain-fashion/src/test/java/vn/fitora/fashion/stylist/FashionStylistAgentTest.java
package vn.fitora.fashion.stylist;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

import static org.assertj.core.api.Assertions.assertThat;

class FashionStylistAgentTest {

    private static final UUID SHIRT = UUID.randomUUID();
    private static final UUID SKIRT = UUID.randomUUID();

    private final EmbeddingClient embeddings = text -> new float[EmbeddingClient.DIMENSIONS];
    private final ProductRetriever retriever = (q, f, k) -> List.of(
            new RetrievedProduct(SHIRT, "Sơ mi trắng", "Áo sơ mi", Gender.FEMALE, "Tối giản",
                    List.of("công sở"), 350_000, 0.9),
            new RetrievedProduct(SKIRT, "Chân váy chữ A", "Chân váy", Gender.FEMALE, "Qua gối",
                    List.of("công sở"), 300_000, 0.8));

    private AgentResponse run(LlmClient llm) {
        FashionStylistAgent agent = new FashionStylistAgent(llm, embeddings, retriever, StylistProfileProvider.NONE);
        return agent.handle(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "Đi phỏng vấn", null, null));
    }

    @SuppressWarnings("unchecked")
    private static List<Object> outfit(AgentResponse r) {
        return (List<Object>) r.data().get("outfit");
    }

    @Test
    void returnsValidatedOutfit() {
        String json = "{\"message\":\"Set công sở nhé.\",\"outfit\":["
                + "{\"productId\":\"" + SHIRT + "\",\"reason\":\"Gọn gàng.\"},"
                + "{\"productId\":\"" + SKIRT + "\",\"reason\":\"Lịch sự.\"}]}";

        AgentResponse r = run(messages -> json);

        assertThat(r.text()).isEqualTo("Set công sở nhé.");
        assertThat(outfit(r)).hasSize(2);
        assertThat(r.metadata()).containsEntry("droppedItems", 0);
        assertThat(r.type()).isEqualTo(vn.fitora.core.agent.AgentResponseType.PRODUCT_LIST);
    }

    @Test
    void dropsInventedProductIds() {
        String json = "{\"message\":\"Ok\",\"outfit\":["
                + "{\"productId\":\"" + UUID.randomUUID() + "\",\"reason\":\"Bịa\"},"
                + "{\"productId\":\"khong-phai-uuid\",\"reason\":\"Bịa\"},"
                + "{\"productId\":\"" + SHIRT + "\",\"reason\":\"Thật\"}]}";

        AgentResponse r = run(messages -> json);

        assertThat(outfit(r)).hasSize(1);
        assertThat(r.metadata()).containsEntry("droppedItems", 2);
    }

    @Test
    void toleratesMarkdownFenceAroundJson() {
        String json = "```json\n{\"message\":\"Ok\",\"outfit\":[]}\n```";

        AgentResponse r = run(messages -> json);

        assertThat(r.text()).isEqualTo("Ok");
        assertThat(outfit(r)).isEmpty();
    }

    @Test
    void fallsBackOnBrokenJson() {
        AgentResponse r = run(messages -> "xin chào, đây không phải JSON");

        assertThat(r.text()).isEqualTo(FashionStylistAgent.FALLBACK_TEXT);
        assertThat(outfit(r)).isEmpty();
        assertThat(r.metadata()).containsEntry("error", "invalid_llm_output");
    }

    @Test
    void fallsBackWhenLlmThrows() {
        AgentResponse r = run(messages -> {
            throw new IllegalStateException("Gemini API error: HTTP 503");
        });

        assertThat(r.text()).isEqualTo(FashionStylistAgent.FALLBACK_TEXT);
        assertThat(r.metadata()).containsEntry("error", "upstream_failure");
    }

    @Test
    void filtersByProfileGender() {
        assertThat(searchFilter(Gender.MALE).gender()).isEqualTo(Gender.MALE);
    }

    @Test
    void noFilterWithoutGender() {
        assertThat(searchFilter(null)).isEqualTo(ProductFilter.none());
    }

    private ProductFilter searchFilter(Gender gender) {
        ProductFilter[] captured = new ProductFilter[1];
        ProductRetriever spy = (q, f, k) -> {
            captured[0] = f;
            return List.of();
        };
        StylistProfileProvider profile = new StylistProfileProvider() {
            @Override
            public String describe(UUID userId) {
                return null;
            }

            @Override
            public Gender gender(UUID userId) {
                return gender;
            }
        };
        new FashionStylistAgent(messages -> "{\"message\":\"Ok\",\"outfit\":[]}", embeddings, spy, profile)
                .handle(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "x", null, null));
        return captured[0];
    }

    @Test
    void flagsOutfitOverBudget() {
        AgentResponse r = runBudget(retriever, "Đi làm, dưới 500k");

        assertThat(r.data()).containsEntry("totalPrice", 650_000L)
                .containsEntry("budget", 500_000L)
                .containsEntry("overBudget", true);
        assertThat(r.text()).contains("650.000đ", "500.000đ");
    }

    @Test
    void keepsTextWithinBudget() {
        AgentResponse r = runBudget(retriever, "Đi làm, dưới 800k");

        assertThat(r.data()).containsEntry("overBudget", false);
        assertThat(r.text()).isEqualTo("Ok");
    }

    @Test
    void filtersByBudget() {
        ProductFilter[] captured = new ProductFilter[1];
        runBudget((q, f, k) -> {
            captured[0] = f;
            return List.of();
        }, "Đi làm, tối đa tám trăm nghìn");

        assertThat(captured[0].maxPrice()).isEqualTo(800_000L);
    }

    private AgentResponse runBudget(ProductRetriever products, String message) {
        String json = "{\"message\":\"Ok\",\"outfit\":[{\"productId\":\"" + SHIRT + "\"},{\"productId\":\""
                + SKIRT + "\"}]}";
        return new FashionStylistAgent(messages -> json, embeddings, products, StylistProfileProvider.NONE)
                .handle(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), message, null, null));
    }


    @Test
    void takesBudgetFromHistory() {
        ProductFilter[] captured = new ProductFilter[1];
        ProductRetriever spy = (q, f, k) -> {
            captured[0] = f;
            return List.of();
        };
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        var context = new vn.fitora.core.conversation.ConversationContext(session, user, List.of(
                new vn.fitora.core.conversation.Message(vn.fitora.core.conversation.MessageRole.USER, "Đi tiệc, dưới 800k", null),
                new vn.fitora.core.conversation.Message(vn.fitora.core.conversation.MessageRole.ASSISTANT, "Tối đa 2 triệu thì đẹp hơn", null)));

        new FashionStylistAgent(messages -> "{\"message\":\"Ok\",\"outfit\":[]}", embeddings, spy,
                StylistProfileProvider.NONE)
                .handle(new AgentRequest(user, session, "Đổi sang váy khác", context, null));

        assertThat(captured[0].maxPrice()).isEqualTo(800_000L);
    }


    @Test
    void womanWearingMenSeesAllGenders() {
        assertThat(filterForMessage("Mình mặc đồ nam được, phối đồ đi chơi", Gender.FEMALE).gender()).isNull();
    }

    @Test
    void buyingForHusbandFiltersMale() {
        assertThat(filterForMessage("Phối đồ đi tiệc cho chồng mình", Gender.FEMALE).gender())
                .isEqualTo(Gender.MALE);
    }

    @Test
    void buyingForOthersHidesProfile() {
        String[] system = new String[1];
        new FashionStylistAgent(messages -> {
            system[0] = messages.get(0).content();
            return "{\"message\":\"Ok\",\"outfit\":[]}";
        }, embeddings, (q, f, k) -> List.of(), profileWith(Gender.FEMALE))
                .handle(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), "Phối đồ cho chồng mình", null, null));

        assertThat(system[0]).contains("Mua cho người khác (nam)").doesNotContain("160");
    }

    private static StylistProfileProvider profileWith(Gender gender) {
        return new StylistProfileProvider() {
            @Override
            public String describe(UUID userId) {
                return "Chiều cao: 160 cm";
            }

            @Override
            public Gender gender(UUID userId) {
                return gender;
            }
        };
    }

    private ProductFilter filterForMessage(String message, Gender gender) {
        ProductFilter[] captured = new ProductFilter[1];
        ProductRetriever spy = (q, f, k) -> {
            captured[0] = f;
            return List.of();
        };
        new FashionStylistAgent(messages -> "{\"message\":\"Ok\",\"outfit\":[]}", embeddings, spy, profileWith(gender))
                .handle(new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), message, null, null));
        return captured[0];
    }


    @Test
    void promptContainsProductIds() {
        String[] captured = new String[1];
        run(messages -> {
            captured[0] = messages.get(0).content();
            return "{\"message\":\"Ok\",\"outfit\":[]}";
        });

        assertThat(captured[0]).contains(SHIRT.toString()).contains("Chân váy chữ A");
        assertThat(captured[0]).doesNotContain("{{products}}").doesNotContain("{{profile}}");
    }
}