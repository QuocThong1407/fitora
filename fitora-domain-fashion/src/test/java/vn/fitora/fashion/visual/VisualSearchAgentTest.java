// fitora-domain-fashion/src/test/java/vn/fitora/fashion/visual/VisualSearchAgentTest.java
package vn.fitora.fashion.visual;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.RetrievedProduct;

import static org.assertj.core.api.Assertions.assertThat;

class VisualSearchAgentTest {

    private static final UUID USER = UUID.randomUUID();

    private static RetrievedProduct product(String name, double score) {
        return new RetrievedProduct(UUID.randomUUID(), name, "Áo sơ mi", Gender.UNISEX,
                "mô tả", List.of("casual"), 300_000, score);
    }

    private static AgentRequest withImage() {
        return new AgentRequest(USER, UUID.randomUUID(), "tìm món giống ảnh", null,
                List.of(new float[EmbeddingClient.DIMENSIONS]));
    }

    @Test
    void returnsProductListAboveThreshold() {
        VisualSearchAgent agent = new VisualSearchAgent((v, f, k) -> List.of(
                product("Áo A", 0.55), product("Áo B", 0.42), product("Áo C", 0.30)));

        AgentResponse r = agent.handle(withImage());

        assertThat(r.type()).isEqualTo(AgentResponseType.PRODUCT_LIST);
        assertThat((List<?>) r.data().get("products")).hasSize(2);
        assertThat(r.text()).contains("Áo A").contains("Áo B").doesNotContain("Áo C");
        assertThat(r.metadata()).doesNotContainKey("error");
    }

    @Test
    void noSimilarItemIsNormalNotError() {
        VisualSearchAgent agent = new VisualSearchAgent((v, f, k) -> List.of(product("Áo C", 0.30)));

        AgentResponse r = agent.handle(withImage());

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.metadata()).doesNotContainKey("error");
        assertThat(r.data()).isEmpty();
    }

    @Test
    void emptyCatalogResultIsNormalNotError() {
        VisualSearchAgent agent = new VisualSearchAgent((v, f, k) -> List.of());

        AgentResponse r = agent.handle(withImage());

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.metadata()).doesNotContainKey("error");
    }

    @Test
    void missingImageAsksForOne() {
        VisualSearchAgent agent = new VisualSearchAgent((v, f, k) -> List.of(product("Áo A", 0.9)));

        AgentResponse r = agent.handle(new AgentRequest(USER, UUID.randomUUID(), "tìm giống", null, null));

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.text()).contains("ảnh");
        assertThat(r.metadata()).doesNotContainKey("error");
    }

    @Test
    void nullCategoryDoesNotBreakMapCopy() {
        RetrievedProduct noCategory = new RetrievedProduct(UUID.randomUUID(), "Áo X", null, Gender.UNISEX,
                null, List.of(), 100_000, 0.60);
        VisualSearchAgent agent = new VisualSearchAgent((v, f, k) -> List.of(noCategory));

        AgentResponse r = agent.handle(withImage());

        assertThat(r.type()).isEqualTo(AgentResponseType.PRODUCT_LIST);
    }

    @Test
    void retrieverFailureReturnsFallbackWithError() {
        VisualSearchAgent agent = new VisualSearchAgent((v, f, k) -> {
            throw new IllegalStateException("db down");
        });

        AgentResponse r = agent.handle(withImage());

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.metadata()).containsEntry("error", "upstream_failure");
    }
}