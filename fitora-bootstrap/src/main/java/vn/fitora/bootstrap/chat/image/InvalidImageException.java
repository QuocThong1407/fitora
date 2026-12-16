// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/image/InvalidImageException.java
package vn.fitora.bootstrap.chat.image;

/**
 * Lỗi ảnh upload (hoặc lỗi đổi ảnh thành vector). Mang theo mã HTTP và mã lỗi.
 */
public class InvalidImageException extends RuntimeException {
    private final int status;
    private final String code;

    public InvalidImageException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}