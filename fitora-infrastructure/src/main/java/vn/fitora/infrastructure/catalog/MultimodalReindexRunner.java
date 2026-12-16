// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/catalog/MultimodalReindexRunner.java
package vn.fitora.infrastructure.catalog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Embed lại các sản phẩm đã có embedding text vào fashion.product_embeddings_mm
 * bằng gemini-embedding-2 (768 chiều). Chuỗi embed giống
 * ProductSeedLoader.embeddingText.
 * Bật bằng fitora.visual.reindex=true (env FITORA_VISUAL_REINDEX=true). Chạy
 * lại được.
 */
@Component
@ConditionalOnProperty(name = "fitora.visual.reindex", havingValue = "true")
class MultimodalReindexRunner implements ApplicationRunner {
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final String DEFAULT_MODEL = "gemini-embedding-2";
    private static final int DIMENSIONS = 768;
    private static final int MAX_ATTEMPTS = 3;
    private static final long PAUSE_MS = 700;

    private static final String SELECT = """
            SELECT p.id, p.name, p.category, p.description, p.style_tags
            FROM fashion.products p
            JOIN fashion.product_embeddings e ON e.product_id = p.id
            WHERE NOT EXISTS (
                SELECT 1 FROM fashion.product_embeddings_mm m WHERE m.product_id = p.id)
            ORDER BY p.id
            """;
    private static final String INSERT = """
            INSERT INTO fashion.product_embeddings_mm (product_id, embedding)
            VALUES (?, ?::public.vector)
            ON CONFLICT (product_id) DO UPDATE SET embedding = EXCLUDED.embedding
            """;

    private record Row(UUID id, String text) {
    }

    private final JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    MultimodalReindexRunner(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        String key = System.getenv("GEMINI_API_KEY");
        if (key == null || key.isBlank()) {
            System.out.println("[REINDEX] Thieu env GEMINI_API_KEY");
            return;
        }
        String model = System.getenv("FITORA_MM_MODEL");
        if (model == null || model.isBlank()) {
            model = DEFAULT_MODEL;
        }

        List<Row> rows = jdbc.query(SELECT, (rs, i) -> {
            String tags = "";
            Array array = rs.getArray("style_tags");
            if (array != null) {
                tags = String.join(", ", (String[]) array.getArray());
            }
            String description = rs.getString("description");
            String text = rs.getString("name") + ". " + rs.getString("category") + ". " + tags + ". "
                    + (description == null ? "" : description);
            return new Row(rs.getObject("id", UUID.class), text);
        });
        System.out.println("[REINDEX] Can embed: " + rows.size() + " san pham (model " + model + ")");

        int done = 0;
        try {
            for (Row row : rows) {
                float[] vector = embedWithRetry(key, model, row.text());
                jdbc.update(INSERT, row.id(), toVectorLiteral(vector));
                done++;
                if (done % 20 == 0) {
                    System.out.println("[REINDEX] " + done + "/" + rows.size());
                }
                Thread.sleep(PAUSE_MS);
            }
        } catch (Exception e) {
            System.out.println("[REINDEX] DUNG: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            System.out.println("[REINDEX] Da xong " + done + "/" + rows.size() + ". Chay lai de lam tiep.");
            return;
        }
        Integer total = jdbc.queryForObject("SELECT count(*) FROM fashion.product_embeddings_mm", Integer.class);
        System.out.println("[REINDEX] Xong " + done + ". Tong trong product_embeddings_mm: " + total + ". Bam Ctrl+C.");
    }

    private float[] embedWithRetry(String key, String model, String text) throws Exception {
        String body = "{\"content\":{\"parts\":[{\"text\":" + mapper.writeValueAsString(text)
                + "}]},\"outputDimensionality\":" + DIMENSIONS + "}";
        for (int attempt = 1;; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(BASE + model + ":embedContent"))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", key)
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = http.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status == 200) {
                JsonNode values = mapper.readTree(response.body()).get("embedding").get("values");
                if (values.size() != DIMENSIONS) {
                    throw new IllegalStateException("Sai so chieu: " + values.size());
                }
                float[] out = new float[DIMENSIONS];
                for (int i = 0; i < DIMENSIONS; i++) {
                    out[i] = (float) values.get(i).doubleValue();
                }
                return out;
            }
            boolean retryable = status == 429 || status >= 500;
            if (!retryable || attempt >= MAX_ATTEMPTS) {
                throw new IllegalStateException("Gemini tra ve " + status + ": " + response.body());
            }
            Thread.sleep(2000L * attempt);
        }
    }

    private static String toVectorLiteral(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Float.toString(v[i]));
        }
        return sb.append(']').toString();
    }
}