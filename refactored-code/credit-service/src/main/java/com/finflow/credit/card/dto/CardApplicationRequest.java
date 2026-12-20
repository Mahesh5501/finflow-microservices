package com.finflow.credit.card.dto;

import com.finflow.credit.scoring.EmploymentType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CardApplicationRequest(
        @NotNull @DecimalMin("0.00") @Digits(integer = 15, fraction = 2) BigDecimal annualIncome,
        @NotNull EmploymentType employmentType,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull @DecimalMin("0.00") @Digits(integer = 15, fraction = 2) BigDecimal existingMonthlyObligations,
        @NotNull @DecimalMin("1000.00") @Digits(integer = 15, fraction = 2) BigDecimal requestedLimit,
        @Pattern(regexp = "^[A-Z]{3}$") String currency
) {
}
