// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/evaluation/RetrievalEvalRunner.java
package vn.fitora.infrastructure.ai.evaluation;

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
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

/**
 * Đo retrieval accuracy (G1): embed câu hỏi -> ProductRetriever.search ->
 * top-K.
 * Chỉ số: Hit rate (>=1 đúng trong top-K), Precision@K, MRR. Không gọi LLM
 * chat.
 */
@Component
@ConditionalOnProperty(name = "fitora.retrieval.eval", havingValue = "true")
class RetrievalEvalRunner implements ApplicationRunner {
    private static final String REPORT_FILE = "retrieval-eval-report.md";
    private static final double TARGET = 0.80;
    private static final long PAUSE_MS = 1000;
    private static final Map<String, String> SETS = new LinkedHashMap<>();

    static {
        SETS.put("Dễ", "eval/retrieval-questions.json");
        SETS.put("Khó", "eval/retrieval-questions-hard.json");
    }

    record EvalFile(String description, int topK, List<EvalQuestion> questions) {
    }

    record EvalQuestion(String id, String group, String query, String category, String styleTag, String gender) {
    }

    record Result(String set, EvalQuestion question, int firstHitRank, int matchCount,
            List<RetrievedProduct> top, String error) {
        boolean hit() {
            return firstHitRank > 0;
        }
    }

    static final class Agg {
        int n;
        int hits;
        double precision;
        double rr;

        void add(Result r, int topK) {
            n++;
            if (r.hit()) {
                hits++;
                rr += 1.0 / r.firstHitRank();
            }
            precision += (double) r.matchCount() / topK;
        }

        String row(String name) {
            return "| " + name + " | " + n + " | " + hits + "/" + n + " ("
                    + String.format(Locale.ROOT, "%.1f%%", n == 0 ? 0.0 : 100.0 * hits / n) + ") | "
                    + String.format(Locale.ROOT, "%.3f", n == 0 ? 0.0 : precision / n) + " | "
                    + String.format(Locale.ROOT, "%.3f", n == 0 ? 0.0 : rr / n) + " |\n";
        }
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
        List<Result> results = new ArrayList<>();
        int topK = 5;
        for (Map.Entry<String, String> set : SETS.entrySet()) {
            EvalFile file;
            try (InputStream in = new ClassPathResource(set.getValue()).getInputStream()) {
                file = mapper.readValue(in, EvalFile.class);
            }
            topK = file.topK() > 0 ? file.topK() : 5;
            for (EvalQuestion q : file.questions()) {
                results.add(evaluate(set.getKey(), q, topK));
                System.out.println("[EVAL] " + set.getKey() + " " + q.id() + " done");
                Thread.sleep(PAUSE_MS);
            }
        }

        String report = buildReport(results, topK);
        System.out.println(report);
        Path out = Path.of(REPORT_FILE).toAbsolutePath();
        Files.writeString(out, report, StandardCharsets.UTF_8);
        System.out.println("[EVAL] Report written to " + out);
    }

    private Result evaluate(String set, EvalQuestion q, int topK) {
        try {
            ProductFilter filter = q.gender() == null
                    ? ProductFilter.none()
                    : new ProductFilter(Gender.valueOf(q.gender()), null, null, List.of());
            List<RetrievedProduct> top = retriever.search(embeddings.embed(q.query()), filter, topK);
            int rank = 0;
            int count = 0;
            for (int i = 0; i < top.size(); i++) {
                if (matches(q, top.get(i))) {
                    count++;
                    if (rank == 0) {
                        rank = i + 1;
                    }
                }
            }
            return new Result(set, q, rank, count, top, null);
        } catch (RuntimeException e) {
            return new Result(set, q, 0, 0, List.of(), e.getClass().getSimpleName() + ": " + e.getMessage());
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
        String header = "| %s | Số câu | Hit rate | Precision@" + topK + " | MRR |\n|---|---|---|---|---|\n";
        Map<String, Agg> bySet = new LinkedHashMap<>();
        Map<String, Agg> byGroup = new LinkedHashMap<>();
        Agg all = new Agg();
        for (Result r : results) {
            bySet.computeIfAbsent(r.set(), k -> new Agg()).add(r, topK);
            byGroup.computeIfAbsent(r.set() + " / " + r.question().group(), k -> new Agg()).add(r, topK);
            all.add(r, topK);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("\n# Báo cáo đo retrieval accuracy\n\n");
        sb.append("- Tiêu chí hit: top-").append(topK).append(" có >=1 sản phẩm thỏa điều kiện\n");
        sb.append("- Precision@").append(topK).append(": số sản phẩm thỏa điều kiện trong top-").append(topK)
                .append(" chia ").append(topK).append(", trung bình theo câu\n");
        sb.append("- MRR: trung bình 1/rank của kết quả đúng đầu tiên (miss = 0)\n");
        sb.append("- Mục tiêu G1: hit rate >= ").append((int) (TARGET * 100)).append("%\n\n");

        sb.append("## Theo bộ câu hỏi\n\n").append(String.format(header, "Bộ"));
        bySet.forEach((k, a) -> sb.append(a.row(k)));
        sb.append(all.row("**Tổng**"));
        double rate = all.n == 0 ? 0 : (double) all.hits / all.n;
        sb.append("\nG1 (tổng): ").append(rate >= TARGET ? "ĐẠT" : "CHƯA ĐẠT").append("\n");

        sb.append("\n## Theo nhóm\n\n").append(String.format(header, "Nhóm"));
        byGroup.forEach((k, a) -> sb.append(a.row(k)));

        sb.append("\n## Câu hit nhưng không đứng đầu (rank > 1)\n\n");
        boolean anyLow = false;
        for (Result r : results) {
            if (r.hit() && r.firstHitRank() > 1) {
                anyLow = true;
                sb.append("- ").append(r.question().id()).append(" rank=").append(r.firstHitRank())
                        .append(": ").append(r.question().query()).append("\n");
            }
        }
        if (!anyLow) {
            sb.append("Không có.\n");
        }

        sb.append("\n## Câu miss\n\n");
        boolean anyMiss = false;
        for (Result r : results) {
            if (r.hit()) {
                continue;
            }
            anyMiss = true;
            EvalQuestion q = r.question();
            sb.append("### ").append(q.id()).append(" (").append(r.set()).append(" / ").append(q.group())
                    .append(")\n");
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