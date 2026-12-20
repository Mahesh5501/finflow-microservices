package com.finflow.banking.idempotency;

public record IdempotentResult<T>(int status, T body, boolean replayed) {
}
