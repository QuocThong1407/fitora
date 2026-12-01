// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/RetrievalEvalRunner.java
package vn.fitora.infrastructure.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

/**
 * Đo retrieval accuracy (G1): embed câu hỏi -> ProductRetriever.search ->
 * top-K.
 * Hit nếu top-K có >=1 sản phẩm thỏa mọi điều kiện khác null. Không gọi LLM
 * chat.
 */
@Component
@ConditionalOnProperty(name = "fitora.retrieval.eval", havingValue = "true")
class RetrievalEvalRunner implements ApplicationRunner {
    private static final String QUESTIONS_PATH = "eval/retrieval-questions.json";
    private static final String REPORT_FILE = "retrieval-eval-report.md";
    private static final double TARGET = 0.80;
    private static final long PAUSE_MS = 1000;

    record EvalFile(String description, int topK, List<EvalQuestion> questions) {
    }

    record EvalQuestion(String id, String group, String query, String category, String styleTag, String gender) {
    }

    record Result(EvalQuestion question, boolean hit, int firstHitRank, List<RetrievedProduct> top, String error) {
    }

    private final EmbeddingClient embeddings;
    private final ProductRetriever retriever;
    private final JsonMapper mapper = JsonMapper.builder().build();

    RetrievalEvalRunner(EmbeddingClient embeddings, ProductRetriever retriever) {
        this.embeddings = embeddings;
        this.retriever = retriever;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException, InterruptedException {
        EvalFile file;
        try (InputStream in = new ClassPathResource(QUESTIONS_PATH).getInputStream()) {
            file = mapper.readValue(in, EvalFile.class);
        }
        int topK = file.topK() > 0 ? file.topK() : 5;

        List<Result> results = new ArrayList<>();
        for (EvalQuestion q : file.questions()) {
            results.add(evaluate(q, topK));
            System.out.println("[EVAL] " + q.id() + " done");
            Thread.sleep(PAUSE_MS);
        }

        String report = buildReport(results, topK);
        System.out.println(report);
        Path out = Path.of(REPORT_FILE).toAbsolutePath();
        Files.writeString(out, report, StandardCharsets.UTF_8);
        System.out.println("[EVAL] Report written to " + out);
    }

    private Result evaluate(EvalQuestion q, int topK) {
        try {
            ProductFilter filter = q.gender() == null
                    ? ProductFilter.none()
                    : new ProductFilter(Gender.valueOf(q.gender()), null, null, List.of());
            List<RetrievedProduct> top = retriever.search(embeddings.embed(q.query()), filter, topK);
            int rank = 0;
            for (int i = 0; i < top.size(); i++) {
                if (matches(q, top.get(i))) {
                    rank = i + 1;
                    break;
                }
            }
            return new Result(q, rank > 0, rank, top, null);
        } catch (RuntimeException e) {
            return new Result(q, false, 0, List.of(), e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static boolean matches(EvalQuestion q, RetrievedProduct p) {
        if (q.category() != null && !nfc(q.category()).equals(nfc(p.category()))) {
            return false;
        }
        if (q.styleTag() != null) {
            String want = nfc(q.styleTag());
            boolean found = p.styleTags().stream().map(RetrievalEvalRunner::nfc).anyMatch(want::equals);
            if (!found) {
                return false;
            }
        }
        if (q.gender() != null) {
            Gender g = Gender.valueOf(q.gender());
            return p.gender() == g || p.gender() == Gender.UNISEX;
        }
        return true;
    }

    private static String nfc(String s) {
        return s == null ? "" : Normalizer.normalize(s.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static String pct(int hit, int total) {
        return total == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%%", 100.0 * hit / total);
    }

    private static String cell(String s) {
        return s == null ? "-" : s.replace("|", "\\|");
    }

    private static String condition(EvalQuestion q) {
        List<String> parts = new ArrayList<>();
        if (q.category() != null) {
            parts.add("category=" + q.category());
        }
        if (q.styleTag() != null) {
            parts.add("tag=" + q.styleTag());
        }
        if (q.gender() != null) {
            parts.add("gender=" + q.gender());
        }
        return String.join(", ", parts);
    }

    private String buildReport(List<Result> results, int topK) {
        Map<String, int[]> byGroup = new LinkedHashMap<>();
        int hits = 0;
        int rankSum = 0;
        for (Result r : results) {
            int[] c = byGroup.computeIfAbsent(r.question().group(), k -> new int[2]);
            c[1]++;
            if (r.hit()) {
                c[0]++;
                hits++;
                rankSum += r.firstHitRank();
            }
        }
        int total = results.size();
        double rate = total == 0 ? 0 : (double) hits / total;

        StringBuilder sb = new StringBuilder();
        sb.append("\n# Báo cáo đo retrieval accuracy\n\n");
        sb.append("- Số câu hỏi: ").append(total).append("\n");
        sb.append("- Tiêu chí: hit nếu top-").append(topK).append(" có >=1 sản phẩm thỏa điều kiện\n");
        sb.append("- Hit rate tổng: **").append(pct(hits, total)).append("** (").append(hits).append("/")
                .append(total).append(")\n");
        sb.append("- Mục tiêu G1: >= ").append((int) (TARGET * 100)).append("% -> ")
                .append(rate >= TARGET ? "ĐẠT" : "CHƯA ĐẠT").append("\n");
        if (hits > 0) {
            sb.append("- Thứ hạng trung bình của kết quả đúng đầu tiên: ")
                    .append(String.format(Locale.ROOT, "%.2f", (double) rankSum / hits)).append("\n");
        }

        sb.append("\n## Theo nhóm\n\n| Nhóm | Hit | Tổng | Tỉ lệ |\n|---|---|---|---|\n");
        byGroup.forEach((g, c) -> sb.append("| ").append(g).append(" | ").append(c[0]).append(" | ")
                .append(c[1]).append(" | ").append(pct(c[0], c[1])).append(" |\n"));

        sb.append("\n## Câu miss\n\n");
        boolean anyMiss = false;
        for (Result r : results) {
            if (r.hit()) {
                continue;
            }
            anyMiss = true;
            EvalQuestion q = r.question();
            sb.append("### ").append(q.id()).append(" (").append(q.group()).append(")\n");
            sb.append("- Câu hỏi: ").append(q.query()).append("\n");
            sb.append("- Kỳ vọng: ").append(condition(q)).append("\n");
            if (r.error() != null) {
                sb.append("- LỖI: ").append(r.error()).append("\n\n");
                continue;
            }
            sb.append("\n| # | Tên | Category | Gender | Tags | Score |\n|---|---|---|---|---|---|\n");
            for (int i = 0; i < r.top().size(); i++) {
                RetrievedProduct p = r.top().get(i);
                sb.append("| ").append(i + 1).append(" | ").append(cell(p.name())).append(" | ")
                        .append(cell(p.category())).append(" | ").append(p.gender()).append(" | ")
                        .append(cell(String.join(", ", p.styleTags()))).append(" | ")
                        .append(String.format(Locale.ROOT, "%.3f", p.score())).append(" |\n");
            }
            sb.append("\n");
        }
        if (!anyMiss) {
            sb.append("Không có câu miss.\n");
        }
        return sb.toString();
    }
}