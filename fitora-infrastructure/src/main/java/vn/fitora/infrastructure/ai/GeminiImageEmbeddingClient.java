// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiImageEmbeddingClient.java
package vn.fitora.infrastructure.ai;

import java.time.Duration;
import java.util.Base64;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.ProviderRetryPolicy;
import vn.fitora.core.RunDeadline;

public class GeminiImageEmbeddingClient implements ImageEmbedder {
    private static final int DIMENSIONS = EmbeddingClient.DIMENSIONS;

    private final RestClient restClient;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ProviderRetryPolicy retry = new ProviderRetryPolicy();

    public GeminiImageEmbeddingClient(RestClient restClient, String model) {
        this.restClient = restClient;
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
        String response = GeminiHttp.post(restClient, "/models/{model}:embedContent", model, body, timeout);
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