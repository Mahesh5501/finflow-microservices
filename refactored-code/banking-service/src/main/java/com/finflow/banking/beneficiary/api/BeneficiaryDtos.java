package com.finflow.banking.beneficiary.api;

import com.finflow.banking.beneficiary.domain.Beneficiary;
import com.finflow.banking.common.Masking;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

public final class BeneficiaryDtos {

    private BeneficiaryDtos() {
    }

    public record AddBeneficiaryRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9 ._-]{0,39}$",
                    message = "nickname must start with a letter or digit") String nickname,
            @NotBlank @Size(max = 100) String beneficiaryName,
            @NotBlank @Pattern(regexp = "^[A-Z]{4}0[A-Z0-9]{6}$", message = "ifsc must be a valid IFSC") String ifsc,
            @NotBlank @Pattern(regexp = "^[0-9]{9,18}$", message = "accountNumber must be 9-18 digits") String accountNumber
    ) {
    }

    public record PayBeneficiaryRequest(
            @NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @Size(max = 140) String narrative
    ) {
    }

    public record BeneficiaryResponse(
            Long id,
            Long accountId,
            String nickname,
            String beneficiaryName,
            String ifsc,
            String accountNumberMasked,
            Instant createdAt
    ) {
        public static BeneficiaryResponse from(Beneficiary beneficiary) {
            return new BeneficiaryResponse(
                    beneficiary.getId(),
                    beneficiary.getAccountId(),
                    beneficiary.getNickname(),
                    beneficiary.getBeneficiaryName(),
                    beneficiary.getIfsc(),
                    Masking.account(beneficiary.getAccountNumber()),
                    beneficiary.getCreatedAt());
        }
    }
}
