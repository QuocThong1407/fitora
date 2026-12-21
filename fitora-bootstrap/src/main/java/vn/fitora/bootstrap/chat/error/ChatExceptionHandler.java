// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/chat/error/ChatExceptionHandler.java
package vn.fitora.bootstrap.chat.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.fitora.bootstrap.api.ApiProblemResponses;
import vn.fitora.bootstrap.chat.ChatController;
import vn.fitora.bootstrap.chat.stream.ChatStreamController;
import vn.fitora.bootstrap.chat.image.ChatImageController;
import vn.fitora.bootstrap.chat.image.InvalidImageException;
import vn.fitora.bootstrap.error.ApiError;
import vn.fitora.core.conversation.ConversationException;
import vn.fitora.core.run.DuplicateRunRequestException;
import vn.fitora.core.run.InstanceUnavailableException;
import vn.fitora.core.run.RunFailedException;
import vn.fitora.core.run.RunOverloadedException;
import vn.fitora.core.run.RunPersistenceException;
import vn.fitora.core.run.RunTimedOutException;

@RestControllerAdvice(assignableTypes = { ChatController.class, ChatStreamController.class, ChatImageController.class })
public class ChatExceptionHandler {
    private static final System.Logger LOG = System.getLogger(ChatExceptionHandler.class.getName());

    @ExceptionHandler(InstanceUnavailableException.class)
    ResponseEntity<ProblemDetail> unavailable(InstanceUnavailableException ex) {
        return ApiProblemResponses.of(HttpStatus.SERVICE_UNAVAILABLE, "INSTANCE_UNAVAILABLE", "Instance is temporarily unavailable.");
    }

    @ExceptionHandler(InvalidImageException.class)
    ResponseEntity<ApiError> invalidImage(InvalidImageException ex) {
        return ResponseEntity.status(ex.status()).body(new ApiError(ex.code(), ex.getMessage()));
    }

    @ExceptionHandler(DuplicateRunRequestException.class)
    ResponseEntity<ProblemDetail> duplicate(DuplicateRunRequestException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                ex.sameRequest() ? "Request already accepted; inspect its run."
                        : "Request identifier is already used for different input.");
        problem.setProperty("code", ex.sameRequest() ? "REQUEST_ALREADY_ACCEPTED" : "REQUEST_ID_CONFLICT");
        if (ex.sameRequest()) {
            problem.setProperty("runId", ex.match().run().id());
            problem.setProperty("sessionId", ex.match().run().conversationId());
            problem.setProperty("runStatus", ex.match().run().status());
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    @ExceptionHandler(RunFailedException.class)
    ResponseEntity<?> runFailure(RunFailedException ex) {
        if (ex.getCause() instanceof InvalidImageException imageFailure) {
            return invalidImage(imageFailure);
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Run failed; please try again later.");
        problem.setProperty("code", "RUN_FAILED");
        problem.setProperty("runId", ex.runId());
        problem.setProperty("sessionId", ex.conversationId());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    @ExceptionHandler(RunOverloadedException.class)
    ResponseEntity<ProblemDetail> overloaded(RunOverloadedException ex) {
        return ApiProblemResponses.of(HttpStatus.SERVICE_UNAVAILABLE, "RUN_OVERLOADED",
                "Run capacity is exhausted; please try again later.");
    }

    @ExceptionHandler(RunPersistenceException.class)
    ResponseEntity<ProblemDetail> persistence(RunPersistenceException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Database operation failed; the result may be unknown. Check the run or request identifier when available.");
        problem.setProperty("code", "RUN_PERSISTENCE_UNAVAILABLE");
        if (ex.runId() != null) problem.setProperty("runId", ex.runId());
        if (ex.conversationId() != null) problem.setProperty("sessionId", ex.conversationId());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    @ExceptionHandler(RunTimedOutException.class)
    ResponseEntity<ProblemDetail> runTimeout(RunTimedOutException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.GATEWAY_TIMEOUT,
                "Run timed out; please try again later.");
        problem.setProperty("code", "RUN_TIMED_OUT");
        problem.setProperty("runId", ex.runId());
        problem.setProperty("sessionId", ex.conversationId());
        return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
        return ResponseEntity.badRequest()
                .body(new ApiError("MALFORMED_REQUEST", "Request body is missing or malformed"));
    }

    @ExceptionHandler(ConversationException.class)
    ResponseEntity<ProblemDetail> conversation(ConversationException ex) {
        return switch (ex.reason()) {
            case NOT_FOUND ->
                ApiProblemResponses.of(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "Conversation not found.");
            case USER_NOT_FOUND ->
                ApiProblemResponses.of(HttpStatus.FORBIDDEN, "USER_NOT_FOUND", "User account is not available.");
            case BUSY ->
                ApiProblemResponses.of(HttpStatus.CONFLICT, "CONVERSATION_BUSY", "A turn is already in progress.");
        };
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ProblemDetail> unexpected(RuntimeException ex) {
        LOG.log(System.Logger.Level.ERROR, "Chat failed ({0}).", ex.getClass().getSimpleName());
        return ApiProblemResponses.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Chat is temporarily unavailable.");
    }
}
