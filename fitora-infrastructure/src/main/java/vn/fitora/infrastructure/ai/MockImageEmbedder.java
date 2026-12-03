// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/MockImageEmbedder.java
package vn.fitora.infrastructure.ai;

import java.util.Arrays;
import java.util.Random;
import vn.fitora.core.EmbeddingClient;
import vn.fitora.core.RunDeadline;

/**
 * Vector giả, xác định: cùng byte ảnh => cùng vector. Chỉ dùng cho chế độ mock.
 */
public class MockImageEmbedder implements ImageEmbedder {
    @Override
    public float[] embedImage(byte[] data, String mimeType, RunDeadline deadline) {
        Random random = new Random(Arrays.hashCode(data));
        int n = EmbeddingClient.DIMENSIONS;
        float[] vector = new float[n];
        double sumSquares = 0;
        for (int i = 0; i < n; i++) {
            vector[i] = (float) random.nextGaussian();
            sumSquares += vector[i] * vector[i];
        }
        float norm = (float) Math.sqrt(sumSquares);
        for (int i = 0; i < n; i++) {
            vector[i] /= norm;
        }
        return vector;
    }
}