package vn.fitora.bootstrap.security;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.fitora.bootstrap.api.ApiProblemResponses;

@RestControllerAdvice(assignableTypes = AuthController.class)
public final class AuthExceptionHandler {
    private static final System.Logger LOG = System.getLogger(AuthExceptionHandler.class.getName());

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> malformed(HttpMessageNotReadableException ex) {
        return ApiProblemResponses.of(HttpStatus.BAD_REQUEST, "INVALID_AUTH_REQUEST", "Invalid authentication request.");
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<ProblemDetail> expected(AuthFailure ex) {
        return switch (ex.reason()) {
            case INVALID_REQUEST -> ApiProblemResponses.of(HttpStatus.BAD_REQUEST, "INVALID_AUTH_REQUEST", "Invalid credentials format.");
            case EMAIL_IN_USE -> ApiProblemResponses.of(HttpStatus.CONFLICT, "EMAIL_IN_USE", "Email is already registered.");
            case INVALID_CREDENTIALS -> ApiProblemResponses.of(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect.");
            case INVALID_REFRESH -> ApiProblemResponses.of(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Refresh token is invalid or expired.");
        };
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ProblemDetail> unexpected(RuntimeException ex) {
        LOG.log(System.Logger.Level.ERROR, "Authentication failed ({0}).", ex.getClass().getSimpleName());
        return ApiProblemResponses.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Authentication is temporarily unavailable.");
    }
}
