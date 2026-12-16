// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/gemini/GeminiImageEmbeddingClient.java
package vn.fitora.infrastructure.ai.gemini;

import java.time.Duration;
import java.util.Base64;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.execution.ProviderRetryPolicy;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.infrastructure.ai.ImageEmbedder;

public class GeminiImageEmbeddingClient implements ImageEmbedder {
    private static final int DIMENSIONS = EmbeddingClient.DIMENSIONS;

    private final GeminiHttp http;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ProviderRetryPolicy retry = new ProviderRetryPolicy();

    GeminiImageEmbeddingClient(GeminiHttp http, String model) {
        this.http = http;
        this.model = model;
    }

    @Override
    public float[] embedImage(byte[] data, String mimeType, RunDeadline deadline) {
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("image is empty");
        }
        if (mimeType == null || mimeType.isBlank()) {
            throw new IllegalArgumentException("mimeType is required");
        }
        String body = buildBody(data, mimeType);
        if (deadline == null) {
            return attempt(body, Duration.ofSeconds(30));
        }
        return retry.execute(deadline, remaining -> attempt(body, remaining));
    }

    private String buildBody(byte[] data, String mimeType) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode inline = root.putObject("content").putArray("parts").addObject().putObject("inline_data");
        inline.put("mime_type", mimeType);
        inline.put("data", Base64.getEncoder().encodeToString(data));
        root.put("outputDimensionality", DIMENSIONS);
        return mapper.writeValueAsString(root);
    }

    private float[] attempt(String body, Duration timeout) {
        String response = http.post("/models/{model}:embedContent", model, body, timeout);
        JsonNode values = mapper.readTree(response).path("embedding").path("values");
        if (values.size() != DIMENSIONS) {
            throw new IllegalStateException(
                    "Gemini image embedding has " + values.size() + " dimensions, expected " + DIMENSIONS);
        }
        float[] vector = new float[DIMENSIONS];
        double sumSquares = 0;
        for (int i = 0; i < DIMENSIONS; i++) {
            vector[i] = (float) values.path(i).asDouble(0);
            sumSquares += vector[i] * vector[i];
        }
        float norm = (float) Math.sqrt(sumSquares);
        if (norm > 0) {
            for (int i = 0; i < DIMENSIONS; i++) {
                vector[i] /= norm;
            }
        }
        return vector;
    }
}
