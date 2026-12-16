// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/mock/MockEmbeddingClient.java
package vn.fitora.infrastructure.ai.mock;

import java.util.Random;
import vn.fitora.core.provider.EmbeddingClient;

/** Deterministic fake embedding: same text => same unit vector. */
public class MockEmbeddingClient implements EmbeddingClient {
    @Override
    public float[] embed(String text) {
        Random random = new Random(text.hashCode());
        float[] vector = new float[DIMENSIONS];
        double sumSquares = 0;
        for (int i = 0; i < DIMENSIONS; i++) {
            vector[i] = (float) random.nextGaussian();
            sumSquares += vector[i] * vector[i];
        }
        float norm = (float) Math.sqrt(sumSquares);
        for (int i = 0; i < DIMENSIONS; i++) {
            vector[i] /= norm;
        }
        return vector;
    }
}