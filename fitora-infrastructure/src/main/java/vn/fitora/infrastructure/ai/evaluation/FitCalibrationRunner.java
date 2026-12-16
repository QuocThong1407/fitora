// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/evaluation/FitCalibrationRunner.java
package vn.fitora.infrastructure.ai.evaluation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.fashion.catalog.ProductFilter;
import vn.fitora.fashion.catalog.ProductRetriever;
import vn.fitora.fashion.catalog.RetrievedProduct;

/**
 * Hiệu chỉnh MIN_SCORE / MIN_GAP của FitAdvisorAgent bằng số thật.
 * Bật bằng fitora.fit.calibration=true (env FITORA_FIT_CALIBRATION=true).
 */
@Component
@ConditionalOnProperty(name = "fitora.fit.calibration", havingValue = "true")
class FitCalibrationRunner implements ApplicationRunner {
    private static final String QUESTIONS = "eval/fit-questions.json";
    private static final String REPORT_FILE = "fit-calibration-report.md";
    // Phải bằng FitAdvisorAgent.TOP_K (package-private nên không tham chiếu được).
    private static final int TOP_K = 3;
    private static final long PAUSE_MS = 1000;
    private static final double[] SCORES = { 0.60, 0.65, 0.70, 0.75, 0.80 };
    private static final double[] GAPS = { 0.00, 0.01, 0.02, 0.03, 0.05, 0.08 };

    record FitFile(String description, List<Q> questions) {
    }

    record Q(String id, String kind, String query, String expected) {
    }

    record Row(Q q, List<RetrievedProduct> top, String error) {
        double score1() {
            return top.isEmpty() ? 0.0 : top.get(0).score();
        }

        // Giống FitAdvisorAgent.isConfident: chỉ có 1 ứng viên thì không xét gap.
        double gap() {
            return top.size() < 2 ? 1.0 : top.get(0).score() - top.get(1).score();
        }

        boolean top1Correct() {
            return q.expected() != null && !top.isEmpty()
                    && nfc(top.get(0).name()).equals(nfc(q.expected()));
        }

        boolean confident(double minScore, double minGap) {
            return !top.isEmpty() && score1() >= minScore && gap() >= minGap;
        }
    }

    private final EmbeddingClient embeddings;
    private final ProductRetriever retriever;
    private final JsonMapper mapper = JsonMapper.builder().build();

    FitCalibrationRunner(EmbeddingClient embeddings, ProductRetriever retriever) {
        this.embeddings = embeddings;
        this.retriever = retriever;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException, InterruptedException {
        FitFile file;
        try (InputStream in = new ClassPathResource(QUESTIONS).getInputStream()) {
            file = mapper.readValue(in, FitFile.class);
        }
        List<Row> rows = new ArrayList<>();
        for (Q q : file.questions()) {
            rows.add(evaluate(q));
            System.out.println("[FIT-CAL] " + q.id() + " done");
            Thread.sleep(PAUSE_MS);
        }
        String report = buildReport(rows);
        System.out.println(report);
        Path out = Path.of(REPORT_FILE).toAbsolutePath();
        Files.writeString(out, report, StandardCharsets.UTF_8);
        System.out.println("[FIT-CAL] Report written to " + out);
    }

    private Row evaluate(Q q) {
        try {
            List<RetrievedProduct> top = retriever.search(embeddings.embed(q.query()), ProductFilter.none(), TOP_K);
            return new Row(q, top, null);
        } catch (RuntimeException e) {
            return new Row(q, List.of(), e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static String nfc(String s) {
        return s == null ? "" : Normalizer.normalize(s.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static String f(double d) {
        return String.format(Locale.ROOT, "%.3f", d);
    }

    private static String cell(String s) {
        return s == null ? "-" : s.replace("|", "\\|");
    }

    private String buildReport(List<Row> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n# Báo cáo hiệu chỉnh ngưỡng Fit Advisor\n\n");
        sb.append("- top-K = ").append(TOP_K).append(", gap = score top-1 - score top-2\n");
        sb.append("- expected = null nghĩa là đáp án đúng là hỏi lại\n\n");

        sb.append("## Từng câu\n\n");
        sb.append("| Id | Loại | Câu hỏi | Kỳ vọng | Top-1 | Score1 | Score2 | Gap | Top-1 đúng |\n");
        sb.append("|---|---|---|---|---|---|---|---|---|\n");
        for (Row r : rows) {
            if (r.error() != null) {
                sb.append("| ").append(r.q().id()).append(" | ").append(r.q().kind()).append(" | ")
                        .append(cell(r.q().query())).append(" | LỖI: ").append(cell(r.error())).append(" |||||||\n");
                continue;
            }
            String top1 = r.top().isEmpty() ? "-" : r.top().get(0).name();
            String s2 = r.top().size() < 2 ? "-" : f(r.top().get(1).score());
            String correct = r.q().expected() == null ? "n/a" : (r.top1Correct() ? "đúng" : "SAI");
            sb.append("| ").append(r.q().id()).append(" | ").append(r.q().kind()).append(" | ")
                    .append(cell(r.q().query())).append(" | ").append(cell(r.q().expected())).append(" | ")
                    .append(cell(top1)).append(" | ").append(f(r.score1())).append(" | ").append(s2)
                    .append(" | ").append(f(r.gap())).append(" | ").append(correct).append(" |\n");
        }

        long answerable = rows.stream().filter(r -> r.q().expected() != null && r.error() == null).count();
        long top1Ok = rows.stream().filter(Row::top1Correct).count();
        sb.append("\nCâu có đáp án: ").append(answerable).append(", top-1 đúng: ").append(top1Ok).append("\n");

        sb.append("\n## Lưới ngưỡng\n\n");
        sb.append("- chot-dung: câu có đáp án, chốt và top-1 đúng (tốt)\n");
        sb.append("- chot-sai: câu có đáp án, chốt nhưng top-1 sai (tệ nhất)\n");
        sb.append("- hoi-lai: câu có đáp án nhưng bị hỏi lại (chấp nhận được, kém tiện)\n");
        sb.append("- chot-nham: câu mơ hồ/không có sản phẩm mà vẫn chốt (tệ)\n");
        sb.append("- hoi-dung: câu mơ hồ/không có sản phẩm và hỏi lại (tốt)\n\n");
        sb.append("| MIN_SCORE | MIN_GAP | chot-dung | chot-sai | hoi-lai | chot-nham | hoi-dung |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (double ms : SCORES) {
            for (double mg : GAPS) {
                int ok = 0;
                int wrong = 0;
                int ask = 0;
                int falseCommit = 0;
                int askOk = 0;
                for (Row r : rows) {
                    if (r.error() != null) {
                        continue;
                    }
                    boolean conf = r.confident(ms, mg);
                    if (r.q().expected() != null) {
                        if (!conf) {
                            ask++;
                        } else if (r.top1Correct()) {
                            ok++;
                        } else {
                            wrong++;
                        }
                    } else if (conf) {
                        falseCommit++;
                    } else {
                        askOk++;
                    }
                }
                sb.append("| ").append(String.format(Locale.ROOT, "%.2f", ms)).append(" | ")
                        .append(String.format(Locale.ROOT, "%.2f", mg)).append(" | ").append(ok).append(" | ")
                        .append(wrong).append(" | ").append(ask).append(" | ").append(falseCommit)
                        .append(" | ").append(askOk).append(" |\n");
            }
        }
        return sb.toString();
    }
}