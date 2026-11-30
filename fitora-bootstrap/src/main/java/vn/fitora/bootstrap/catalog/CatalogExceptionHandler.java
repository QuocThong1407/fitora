package vn.fitora.bootstrap.catalog;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import vn.fitora.bootstrap.api.ApiProblemResponses;
import vn.fitora.fashion.catalog.CatalogException;

@RestControllerAdvice(assignableTypes = CatalogController.class)
class CatalogExceptionHandler {
    private static final System.Logger LOGGER = System.getLogger(CatalogExceptionHandler.class.getName());

    @ExceptionHandler(CatalogException.class)
    ResponseEntity<ProblemDetail> catalogFailure(CatalogException failure) {
        return switch (failure.reason()) {
            case INVALID_QUERY -> ApiProblemResponses.invalidParameter(failure.parameter(), failure.getMessage());
            case UNAVAILABLE -> ApiProblemResponses.of(HttpStatus.SERVICE_UNAVAILABLE, "CATALOG_UNAVAILABLE",
                    failure.getMessage());
        };
    }

    @ExceptionHandler(RuntimeException.class)
    ResponseEntity<ProblemDetail> unexpected(RuntimeException failure) {
        LOGGER.log(System.Logger.Level.ERROR, "Catalog search failed ({0}).", failure.getClass().getSimpleName());
        return ApiProblemResponses.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "The catalog search could not be completed.");
    }
}
