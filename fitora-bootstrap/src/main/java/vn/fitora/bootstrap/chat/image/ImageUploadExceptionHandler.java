// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/image/ImageUploadExceptionHandler.java
package vn.fitora.bootstrap.chat.image;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import vn.fitora.bootstrap.error.ApiError;

/** Lỗi xảy ra trước khi vào controller (file quá lớn, thiếu phần "image"). */
@RestControllerAdvice
public class ImageUploadExceptionHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiError> tooLarge(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ApiError("IMAGE_TOO_LARGE", "Image must be at most 5 MB"));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ApiError> missingPart(MissingServletRequestPartException ex) {
        return ResponseEntity.badRequest().body(new ApiError("IMAGE_REQUIRED", "Image is required"));
    }
}