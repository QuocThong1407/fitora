package vn.fitora.bootstrap.chat.history;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.fitora.bootstrap.api.ApiProblemResponses;
import vn.fitora.core.conversation.ConversationException;

@RestControllerAdvice(assignableTypes = ConversationHistoryController.class)
public final class ConversationHistoryExceptionHandler {
    private static final System.Logger LOG = System.getLogger(ConversationHistoryExceptionHandler.class.getName());
    @ExceptionHandler(ConversationHistoryController.InvalidHistoryParameter.class)
    ResponseEntity<ProblemDetail> invalid() {
        return ApiProblemResponses.of(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETER", "Invalid history request.");
    }
    @ExceptionHandler(ConversationException.class)
    ResponseEntity<ProblemDetail> missing() {
        return ApiProblemResponses.of(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "Conversation not found.");
    }
    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ProblemDetail> unexpected(RuntimeException ex) {
        LOG.log(System.Logger.Level.ERROR, "Conversation history failed ({0}).", ex.getClass().getSimpleName());
        return ApiProblemResponses.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Conversation history is temporarily unavailable.");
    }
}
