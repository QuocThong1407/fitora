package vn.fitora.fashion;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentOrchestrator;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.RetrievedProduct;
import vn.fitora.fashion.fit.BodyMeasurements;
import vn.fitora.fashion.fit.FitAdvisorAgent;
import vn.fitora.fashion.fit.ProductSizeChart;
import vn.fitora.fashion.fit.SizeEntry;
import vn.fitora.fashion.stylist.FashionStylistAgent;
import vn.fitora.fashion.stylist.StylistProfileProvider;
import vn.fitora.fashion.routing.MockFashionIntentClassifier;
import static org.assertj.core.api.Assertions.assertThat;

class MockAgentFlowTest {
    @Test void routesBothRealAgentsUsingControlledDependencies() {
        UUID productId = UUID.randomUUID();
        var product = new RetrievedProduct(productId, "Áo", "Áo", Gender.UNISEX, "", List.of(), 200000, 0.95);
        EmbeddingClient embeddings = text -> new float[EmbeddingClient.DIMENSIONS];
        var stylist = new FashionStylistAgent(messages -> "{\"message\":\"mock stylist\",\"outfit\":[]}",
                embeddings, (v, f, k) -> List.of(product), StylistProfileProvider.NONE);
        var chart = new ProductSizeChart(productId, "Áo", "Áo", List.of(
                new SizeEntry("M", 92.0, 76.0, 94.0, null, null, null, null)));
        var fit = new FitAdvisorAgent(embeddings, (v, f, k) -> List.of(product), id -> Optional.of(chart),
                id -> Optional.of(new BodyMeasurements(168.0, 62.0, 90.0, 74.0, 92.0)));
        var router = new AgentOrchestrator(List.of(stylist, fit), new MockFashionIntentClassifier());

        assertThat(router.handle(request("Gợi ý phối đồ")).metadata()).containsEntry("agent", "fashion-stylist");
        var fitResponse = router.handle(request("Phối đồ và tư vấn size"));
        assertThat(fitResponse.data()).containsEntry("size", "M");
        assertThat(fitResponse.metadata()).containsEntry("agent", "fit-advisor");
    }

    private static AgentRequest request(String message) {
        return new AgentRequest(UUID.randomUUID(), UUID.randomUUID(), message, null, null);
    }
}
