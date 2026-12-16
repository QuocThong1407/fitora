// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/gemini/GeminiEmbeddingClient.java
package vn.fitora.infrastructure.ai.gemini;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import vn.fitora.core.provider.EmbeddingClient;

public class GeminiEmbeddingClient implements EmbeddingClient {
    private final GeminiHttp http;
    private final String model;
    private final JsonMapper mapper = JsonMapper.builder().build();

    GeminiEmbeddingClient(GeminiHttp http, String model) {
        this.http = http;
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

        String response = http.post(
                "/models/{model}:embedContent", model, mapper.writeValueAsString(body), timeout);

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
