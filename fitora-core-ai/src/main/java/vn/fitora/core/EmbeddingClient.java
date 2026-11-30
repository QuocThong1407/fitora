// fitora-core-ai/src/main/java/vn/fitora/core/EmbeddingClient.java
package vn.fitora.core;

public interface EmbeddingClient {
    int DIMENSIONS = 768;

    float[] embed(String text);
}