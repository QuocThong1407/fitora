package vn.fitora.bootstrap.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

public final class ApiProblemResponses {
    private ApiProblemResponses() {
    }

    public static ResponseEntity<ProblemDetail> of(HttpStatus status, String code, String clientMessage) {
        return response(problem(status, code, clientMessage));
    }

    public static ResponseEntity<ProblemDetail> invalidParameter(String parameter, String clientMessage) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETER", clientMessage);
        problem.setProperty("parameter", parameter);
        return response(problem);
    }

    private static ProblemDetail problem(HttpStatus status, String code, String clientMessage) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, clientMessage);
        problem.setProperty("code", code);
        return problem;
    }

    private static ResponseEntity<ProblemDetail> response(ProblemDetail problem) {
        return ResponseEntity.status(problem.getStatus()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }
}
