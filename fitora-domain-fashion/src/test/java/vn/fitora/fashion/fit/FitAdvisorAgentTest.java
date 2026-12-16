// fitora-domain-fashion/src/test/java/vn/fitora/fashion/fit/FitAdvisorAgentTest.java
package vn.fitora.fashion.fit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.RetrievedProduct;

import static org.assertj.core.api.Assertions.assertThat;

class FitAdvisorAgentTest {

    private static final UUID USER = UUID.randomUUID();
    private static final UUID P1 = UUID.randomUUID();
    private static final UUID P2 = UUID.randomUUID();

    private static final ProductSizeChart CHART = new ProductSizeChart(P1, "Áo sơ mi A", "Áo sơ mi", List.of(
            new SizeEntry("M", 92.0, 76.0, 94.0, 72.0, null, new Range(165, 170), new Range(58, 65)),
            new SizeEntry("L", 96.0, 80.0, 98.0, 74.0, null, new Range(168, 174), new Range(63, 70))));

    private static final BodyMeasurements BODY = new BodyMeasurements(168.0, 62.0, 90.0, 78.0, 94.0);

    private static RetrievedProduct product(UUID id, String name, double score) {
        return new RetrievedProduct(id, name, "Áo sơ mi", Gender.UNISEX, "mô tả", List.of("casual"), 300_000, score);
    }

    private static AgentRequest request(String message) {
        return new AgentRequest(USER, UUID.randomUUID(), message, null, List.of());
    }

    private static FitAdvisorAgent agent(List<RetrievedProduct> found, Optional<BodyMeasurements> body) {
        EmbeddingClient embeddings = text -> new float[EmbeddingClient.DIMENSIONS];
        return new FitAdvisorAgent(embeddings, (v, f, k) -> found,
                id -> id.equals(P1) ? Optional.of(CHART) : Optional.empty(), userId -> body);
    }

    @Test
    void confidentMatchReturnsSizeAdvice() {
        AgentResponse r = agent(List.of(product(P1, "Áo sơ mi A", 0.9), product(P2, "Áo B", 0.7)),
                Optional.of(BODY)).handle(request("size áo sơ mi A"));

        assertThat(r.type()).isEqualTo(AgentResponseType.SIZE_ADVICE);
        assertThat(r.data()).containsEntry("size", "L").containsEntry("status", "RECOMMENDED");
        assertThat(r.text()).contains("Áo sơ mi A").contains("size L");
    }

    @Test
    void closeScoresAskWhichProduct() {
        AgentResponse r = agent(List.of(product(P1, "Áo sơ mi A", 0.80), product(P2, "Áo B", 0.79)),
                Optional.of(BODY)).handle(request("size áo sơ mi"));

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.text()).contains("Áo sơ mi A").contains("Áo B");
    }

    @Test
    void lowScoreAsksInsteadOfGuessing() {
        AgentResponse r = agent(List.of(product(P1, "Áo sơ mi A", 0.3)), Optional.of(BODY))
                .handle(request("size gì vậy"));

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
    }

    @Test
    void noProfileAsksForMeasurements() {
        AgentResponse r = agent(List.of(product(P1, "Áo sơ mi A", 0.9)), Optional.empty())
                .handle(request("size áo sơ mi A"));

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.text()).contains("số đo");
    }

    @Test
    void profileWithoutUsableMeasurementsAsksForMeasurements() {
        AgentResponse r = agent(List.of(product(P1, "Áo sơ mi A", 0.9)),
                Optional.of(new BodyMeasurements(170.0, 60.0, null, null, null)))
                .handle(request("size áo sơ mi A"));

        assertThat(r.type()).isEqualTo(AgentResponseType.TEXT);
        assertThat(r.text()).contains("số đo");
    }

    @Test
    void tooLargeIsStillSizeAdvice() {
        AgentResponse r = agent(List.of(product(P1, "Áo sơ mi A", 0.9)),
                Optional.of(new BodyMeasurements(null, null, 120.0, null, null)))
                .handle(request("size áo sơ mi A"));

        assertThat(r.type()).isEqualTo(AgentResponseType.SIZE_ADVICE);
        assertThat(r.data()).containsEntry("status", "TOO_LARGE");
    }

    @Test
    void blankMessageAndFailuresDoNotThrow() {
        assertThat(agent(List.of(), Optional.empty()).handle(request("  ")).type())
                .isEqualTo(AgentResponseType.TEXT);

        EmbeddingClient broken = text -> {
            throw new IllegalStateException("boom");
        };
        FitAdvisorAgent failing = new FitAdvisorAgent(broken, (v, f, k) -> List.of(),
                id -> Optional.empty(), userId -> Optional.empty());
        assertThat(failing.handle(request("size áo")).type()).isEqualTo(AgentResponseType.TEXT);
    }
}