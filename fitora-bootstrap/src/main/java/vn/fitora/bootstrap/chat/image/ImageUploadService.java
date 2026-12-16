// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/image/ImageUploadService.java
package vn.fitora.bootstrap.chat.image;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.infrastructure.ai.ImageEmbedder;

/** Validates image uploads and builds their vectors in memory. */
@Service
public class ImageUploadService {
    static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final Duration EMBED_TIMEOUT = Duration.ofSeconds(20);

    private final ImageEmbedder embedder;

    public ImageUploadService(ImageEmbedder embedder) {
        this.embedder = embedder;
    }

    record Prepared(byte[] data, String mime, String digest) {
    }

    Prepared prepare(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new InvalidImageException(400, "IMAGE_REQUIRED", "Image is required");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new InvalidImageException(413, "IMAGE_TOO_LARGE", "Image must be at most 5 MB");
        }
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (data.length > MAX_BYTES) {
            throw new InvalidImageException(413, "IMAGE_TOO_LARGE", "Image must be at most 5 MB");
        }
        String mime = detectMime(data);
        if (mime == null) {
            throw new InvalidImageException(400, "IMAGE_UNSUPPORTED_TYPE",
                    "Only JPEG, PNG or WebP images are accepted");
        }
        return new Prepared(data, mime, sha256(data));
    }

    float[] embed(Prepared image, RunDeadline runDeadline) {
        RunDeadline embeddingDeadline = runDeadline.remaining().compareTo(EMBED_TIMEOUT) <= 0
                ? runDeadline : RunDeadline.after(EMBED_TIMEOUT);
        try {
            return embedder.embedImage(image.data(), image.mime(), embeddingDeadline);
        } catch (RuntimeException ex) {
            throw new InvalidImageException(503, "IMAGE_EMBEDDING_FAILED", "Image search is temporarily unavailable");
        }
    }

    static String detectMime(byte[] d) {
        if (d.length >= 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (d.length >= 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return "image/png";
        }
        if (d.length >= 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
