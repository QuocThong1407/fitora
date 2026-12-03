// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiEmbeddingClient.java
package vn.fitora.infrastructure.ai;

import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.EmbeddingClient;

public class GeminiEmbeddingClient implements EmbeddingClient {
    private final RestClient restClient;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public GeminiEmbeddingClient(RestClient restClient, String model) {
        this.restClient = restClient;
        this.model = model;
    }

    @Override
    public float[] embed(String text) {
        return embedAttempt(text, java.time.Duration.ofSeconds(30));
    }

    @Override
    public float[] embedAttempt(String text, java.time.Duration timeout) {
        ObjectNode body = mapper.createObjectNode();
        body.putObject("content").putArray("parts").addObject().put("text", text);
        body.put("outputDimensionality", DIMENSIONS);

        String response = GeminiHttp.post(
                restClient, "/models/{model}:embedContent", model, mapper.writeValueAsString(body), timeout);

        JsonNode values = mapper.readTree(response).path("embedding").path("values");
        if (values.size() != DIMENSIONS) {
            throw new IllegalStateException(
                    "Gemini embedding has " + values.size() + " dimensions, expected " + DIMENSIONS);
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
