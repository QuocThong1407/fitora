package vn.fitora.bootstrap.chat.run;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.fitora.bootstrap.api.ApiProblemResponses;
import vn.fitora.core.run.RunPersistenceException;

@RestControllerAdvice(assignableTypes = RunController.class)
final class RunPersistenceExceptionHandler {
    @ExceptionHandler(RunPersistenceException.class)
    ResponseEntity<ProblemDetail> unavailable(RunPersistenceException ex) {
        return ApiProblemResponses.of(HttpStatus.SERVICE_UNAVAILABLE, "RUN_PERSISTENCE_UNAVAILABLE", "Run lookup is temporarily unavailable.");
    }
}
