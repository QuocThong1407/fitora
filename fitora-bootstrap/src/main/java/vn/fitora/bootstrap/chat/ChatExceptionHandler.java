package vn.fitora.bootstrap.chat;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.fitora.bootstrap.api.ApiProblemResponses;
import vn.fitora.bootstrap.error.ApiError;
import vn.fitora.core.ConversationException;

@RestControllerAdvice(assignableTypes = ChatController.class)
public class ChatExceptionHandler {
    private static final System.Logger LOG = System.getLogger(ChatExceptionHandler.class.getName());

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest().body(new ApiError("MALFORMED_REQUEST", "Request body is missing or malformed"));
    }

    @ExceptionHandler(ConversationException.class)
    ResponseEntity<ProblemDetail> conversation(ConversationException ex) {
        return switch (ex.reason()) {
            case NOT_FOUND -> ApiProblemResponses.of(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "Conversation not found.");
            case USER_NOT_FOUND -> ApiProblemResponses.of(HttpStatus.FORBIDDEN, "USER_NOT_FOUND", "User account is not available.");
            case BUSY -> ApiProblemResponses.of(HttpStatus.CONFLICT, "CONVERSATION_BUSY", "A turn is already in progress.");
        };
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ProblemDetail> unexpected(RuntimeException ex) {
        LOG.log(System.Logger.Level.ERROR, "Chat failed ({0}).", ex.getClass().getSimpleName());
        return ApiProblemResponses.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Chat is temporarily unavailable.");
    }
}
