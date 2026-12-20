package com.finflow.banking.common;

import org.springframework.http.HttpStatus;

/** Business/domain error rendered as RFC 7807 with a stable machine-readable {@code code}. */
public class BankingException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BankingException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static BankingException notFound(String code, String message) {
        return new BankingException(HttpStatus.NOT_FOUND, code, message);
    }

    public static BankingException badRequest(String code, String message) {
        return new BankingException(HttpStatus.BAD_REQUEST, code, message);
    }

    public static BankingException forbidden(String code, String message) {
        return new BankingException(HttpStatus.FORBIDDEN, code, message);
    }

    public static BankingException conflict(String code, String message) {
        return new BankingException(HttpStatus.CONFLICT, code, message);
    }

    public static BankingException unprocessable(String code, String message) {
        return new BankingException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
