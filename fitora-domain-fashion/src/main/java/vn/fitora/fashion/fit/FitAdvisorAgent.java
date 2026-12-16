// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/FitAdvisorAgent.java
package vn.fitora.fashion.fit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import vn.fitora.core.agent.Agent;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.AgentResponse;
import vn.fitora.core.agent.AgentResponseType;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

public class FitAdvisorAgent implements Agent {

    public static final String NAME = "fit-advisor";
    public static final String INTENT = "size_advice";

    static final int TOP_K = 3;
    // Hiệu chỉnh theo fit-calibration-report.md (17 câu): gap tách nhóm đúng/mơ hồ tốt hơn score.
    static final double MIN_SCORE = 0.70;
    static final double MIN_GAP = 0.03;

    private static final String FALLBACK = "Xin lỗi, mình chưa tư vấn size được lúc này. Bạn thử lại sau nhé.";

    private final EmbeddingClient embeddings;
    private final ProductRetriever retriever;
    private final SizeChartProvider charts;
    private final MeasurementProvider measurements;
    private final SizeRecommender recommender = new SizeRecommender();

    public FitAdvisorAgent(EmbeddingClient embeddings, ProductRetriever retriever,
            SizeChartProvider charts, MeasurementProvider measurements) {
        this.embeddings = embeddings;
        this.retriever = retriever;
        this.charts = charts;
        this.measurements = measurements;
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
            return advise(request);
        } catch (RuntimeException e) {
            return new AgentResponse(FALLBACK, AgentResponseType.TEXT, Map.of(), Map.of("error", "upstream_failure"));
        }
    }

    private AgentResponse advise(AgentRequest request) {
        String message = request.message();
        if (message == null || message.isBlank()) {
            return text("Bạn muốn hỏi size của sản phẩm nào?");
        }

        List<RetrievedProduct> candidates = retriever.search(embeddings.embed(message, request.deadline()), ProductFilter.none(), TOP_K);
        if (candidates.isEmpty()) {
            return text("Mình chưa tìm thấy sản phẩm nào khớp. Bạn nói rõ tên sản phẩm giúp mình nhé.");
        }
        if (!isConfident(candidates)) {
            String names = candidates.stream().map(RetrievedProduct::name)
                    .collect(Collectors.joining("; "));
            return text("Bạn muốn hỏi size của món nào: " + names + "?");
        }

        RetrievedProduct product = candidates.get(0);
        Optional<ProductSizeChart> chart = charts.find(product.id());
        if (chart.isEmpty()) {
            return text("Sản phẩm \"" + product.name() + "\" chưa có bảng size để mình tư vấn.");
        }
        if (request.userId() == null) {
            return text(askMeasurements(product));
        }
        Optional<BodyMeasurements> body = measurements.find(request.userId());
        if (body.isEmpty()) {
            return text(askMeasurements(product));
        }

        SizeRecommendation rec = recommender.recommend(chart.get(), body.get());
        if (rec.status() == SizeFitStatus.NO_MEASUREMENTS) {
            return text(askMeasurements(product));
        }
        return sizeAdvice(product, rec);
    }

    private static boolean isConfident(List<RetrievedProduct> c) {
        RetrievedProduct top = c.get(0);
        if (top.score() < MIN_SCORE) {
            return false;
        }
        return c.size() == 1 || top.score() - c.get(1).score() >= MIN_GAP;
    }

    private static String askMeasurements(RetrievedProduct p) {
        return "Để tư vấn size cho \"" + p.name() + "\", bạn hãy bổ sung số đo "
                + "(ngực, eo, mông, chiều cao, cân nặng) vào hồ sơ của bạn nhé.";
    }

    private static AgentResponse sizeAdvice(RetrievedProduct p, SizeRecommendation rec) {
        StringBuilder sb = new StringBuilder();
        if (rec.status() == SizeFitStatus.RECOMMENDED) {
            sb.append("Với \"").append(p.name()).append("\", mình gợi ý size ")
                    .append(rec.size()).append(" dựa trên số đo ")
                    .append(String.join(", ", rec.usedMeasurements())).append(" của bạn.");
        } else {
            sb.append("Với \"").append(p.name())
                    .append("\", mình chưa có size nào vừa với số đo của bạn.");
        }
        for (String note : rec.notes()) {
            sb.append(' ').append(note);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("productId", p.id().toString());
        data.put("productName", p.name());
        data.put("status", rec.status().name());
        if (rec.size() != null) {
            data.put("size", rec.size());
        }
        data.put("usedMeasurements", rec.usedMeasurements());
        data.put("notes", rec.notes());
        return new AgentResponse(sb.toString(), AgentResponseType.SIZE_ADVICE, data, Map.of());
    }

    private static AgentResponse text(String text) {
        return new AgentResponse(text, AgentResponseType.TEXT, Map.of(), Map.of());
    }
}
