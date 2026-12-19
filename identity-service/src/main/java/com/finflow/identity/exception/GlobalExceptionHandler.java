package com.finflow.identity.exception;

import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns exceptions into RFC 7807 {@code application/problem+json}:
 * {@code type, title, status, detail, code, correlationId [, errors[]]}.
 * Controllers stay clean — they throw; this class owns HTTP mapping.
 * Standard Spring MVC exceptions are handled by {@link ResponseEntityExceptionHandler} and enriched here.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> api(ApiException ex) {
        return problem(ProblemDetails.of(ex.getStatus(), ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> constraintViolation(ConstraintViolationException ex) {
        List<Map<String, String>> errors = ex.getConstraintViolations().stream()
                .map(violation -> fieldError(String.valueOf(violation.getPropertyPath()), violation.getMessage()))
                .toList();
        return problem(ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", errors));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException ex) {
        return problem(ProblemDetails.of(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> conflict(DataIntegrityViolationException ex) {
        return problem(ProblemDetails.of(HttpStatus.CONFLICT, "DATA_CONFLICT", "Duplicate or constraint violation"));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> optimisticLock(ObjectOptimisticLockingFailureException ex) {
        return problem(ProblemDetails.of(HttpStatus.CONFLICT, "CONCURRENT_MODIFICATION",
                "Resource was modified concurrently — reload and retry"));
    }

    /** Covers {@code @PreAuthorize} denials raised inside controllers. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> accessDenied(AccessDeniedException ex) {
        return problem(ProblemDetails.of(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> unexpected(Exception ex) {
        log.error("Unhandled exception type={}", ex.getClass().getName(), ex);
        return problem(ProblemDetails.of(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Unexpected error"));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> fieldError(error.getField(), error.getDefaultMessage()))
                .toList();
        ProblemDetail body = ProblemDetails.withErrors(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", errors);
        return ResponseEntity.badRequest().headers(headers).body(body);
    }

    /** Adds {@code code} + {@code correlationId} to problems produced by the Spring MVC base handler. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        String code = codeFor(statusCode);
        ProblemDetail problem;
        if (body instanceof ProblemDetail existing) {
            problem = ProblemDetails.of(statusCode, code, existing.getDetail());
        } else {
            problem = ProblemDetails.of(statusCode, code, ex.getMessage());
        }
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    private static ResponseEntity<ProblemDetail> problem(ProblemDetail body) {
        return ResponseEntity.status(body.getStatus()).body(body);
    }

    private static Map<String, String> fieldError(String field, String message) {
        Map<String, String> error = new LinkedHashMap<>();
        error.put("field", field);
        error.put("message", message);
        return error;
    }

    private static String codeFor(HttpStatusCode statusCode) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        if (status == null) {
            return "ERROR";
        }
        return switch (status) {
            case PAYLOAD_TOO_LARGE -> "DOCUMENT_TOO_LARGE";
            case BAD_REQUEST -> "BAD_REQUEST";
            default -> status.name();
        };
    }
}
