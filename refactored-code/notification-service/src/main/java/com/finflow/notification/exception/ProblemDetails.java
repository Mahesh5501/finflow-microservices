package com.finflow.notification.exception;

import com.finflow.notification.common.CorrelationId;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import java.net.URI;
import java.util.List;
import java.util.Map;

/** Builds RFC 7807 bodies: type, title, status, detail, code, correlationId, errors[]. */
public final class ProblemDetails {

    private static final String TYPE_PREFIX = "https://finflow.dev/problems/";

    private ProblemDetails() {
    }

    public static ProblemDetail of(HttpStatus status, String code, String detail) {
        return of(status, code, detail, List.of());
    }

    public static ProblemDetail of(HttpStatus status, String code, String detail, List<Map<String, String>> errors) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_PREFIX + code.toLowerCase().replace('_', '-')));
        problem.setTitle(status.getReasonPhrase());
        problem.setProperty("code", code);
        problem.setProperty("correlationId", CorrelationId.current());
        problem.setProperty("errors", errors);
        return problem;
    }
}
