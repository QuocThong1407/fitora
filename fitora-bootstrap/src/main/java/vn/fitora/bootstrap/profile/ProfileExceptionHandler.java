// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/profile/ProfileExceptionHandler.java
package vn.fitora.bootstrap.profile;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.fitora.bootstrap.api.ApiProblemResponses;
import vn.fitora.fashion.profile.ProfileUpdater;

@RestControllerAdvice(assignableTypes = ProfileController.class)
public final class ProfileExceptionHandler {
    private static final System.Logger LOG = System.getLogger(ProfileExceptionHandler.class.getName());

    @ExceptionHandler({ IllegalArgumentException.class, HttpMessageNotReadableException.class })
    ResponseEntity<ProblemDetail> invalid(Exception ex) {
        return ApiProblemResponses.of(HttpStatus.BAD_REQUEST, "INVALID_PROFILE", "Invalid profile request.");
    }

    @ExceptionHandler(ProfileUpdater.ProfileUserNotFoundException.class)
    ResponseEntity<ProblemDetail> userNotFound(ProfileUpdater.ProfileUserNotFoundException ex) {
        return ApiProblemResponses.of(HttpStatus.FORBIDDEN, "USER_NOT_FOUND", "User account is not available.");
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ProblemDetail> unexpected(RuntimeException ex) {
        LOG.log(System.Logger.Level.ERROR, "Profile update failed ({0}).", ex.getClass().getSimpleName());
        return ApiProblemResponses.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Profile is temporarily unavailable.");
    }
}