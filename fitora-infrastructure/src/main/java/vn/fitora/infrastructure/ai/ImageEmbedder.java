// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/ImageEmbedder.java
package vn.fitora.infrastructure.ai;

import vn.fitora.core.execution.RunDeadline;

/** Đổi ảnh thành vector 768 chiều ngay trong bộ nhớ. Không ghi đĩa. */
public interface ImageEmbedder {
    float[] embedImage(byte[] data, String mimeType, RunDeadline deadline);
}