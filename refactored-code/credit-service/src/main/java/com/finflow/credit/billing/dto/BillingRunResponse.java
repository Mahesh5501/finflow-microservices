package com.finflow.credit.billing.dto;

import java.time.LocalDate;

public record BillingRunResponse(LocalDate asOf, int statementsGenerated, int lateFeesCharged, int failures) {
}
