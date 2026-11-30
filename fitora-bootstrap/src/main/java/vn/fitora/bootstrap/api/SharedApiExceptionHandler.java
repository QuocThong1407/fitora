package vn.fitora.bootstrap.api;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class SharedApiExceptionHandler {
    @ExceptionHandler(InvalidRequestParameterException.class)
    ResponseEntity<ProblemDetail> invalidParameter(InvalidRequestParameterException failure) {
        return ApiProblemResponses.invalidParameter(failure.parameter(), failure.getMessage());
    }
}
