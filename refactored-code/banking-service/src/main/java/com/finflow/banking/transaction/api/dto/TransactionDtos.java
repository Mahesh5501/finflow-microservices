package com.finflow.banking.transaction.api.dto;

import com.finflow.banking.ledger.domain.Channel;
import com.finflow.banking.ledger.domain.Direction;
import com.finflow.banking.ledger.domain.JournalStatus;
import com.finflow.banking.ledger.domain.JournalType;
import com.finflow.banking.transaction.domain.ExternalTransferStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class TransactionDtos {

    private static final String ACCOUNT_NUMBER = "^[0-9]{12}$";
    private static final String CURRENCY = "^[A-Z]{3}$";

    private TransactionDtos() {
    }

    public record DepositRequest(
            @NotBlank @Pattern(regexp = ACCOUNT_NUMBER, message = "accountNumber must be 12 digits") String accountNumber,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @Pattern(regexp = CURRENCY) String currency,
            @Size(max = 140) String narrative
    ) {
    }

    public record WithdrawalRequest(
            @NotBlank @Pattern(regexp = ACCOUNT_NUMBER, message = "accountNumber must be 12 digits") String accountNumber,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @Pattern(regexp = CURRENCY) String currency,
            @Size(max = 140) String narrative
    ) {
    }

    public record TransferRequest(
            @NotBlank @Pattern(regexp = ACCOUNT_NUMBER, message = "fromAccountNumber must be 12 digits") String fromAccountNumber,
            @NotBlank @Pattern(regexp = ACCOUNT_NUMBER, message = "toAccountNumber must be 12 digits") String toAccountNumber,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @Pattern(regexp = CURRENCY) String currency,
            @Size(max = 140) String narrative
    ) {
    }

    public record ExternalTransferRequest(
            @NotBlank @Pattern(regexp = ACCOUNT_NUMBER, message = "fromAccountNumber must be 12 digits") String fromAccountNumber,
            @NotBlank @Pattern(regexp = "^[A-Z]{4}0[A-Z0-9]{6}$", message = "beneficiaryIfsc must be a valid IFSC") String beneficiaryIfsc,
            @NotBlank @Pattern(regexp = "^[0-9]{9,18}$", message = "beneficiaryAccountNumber must be 9-18 digits") String beneficiaryAccountNumber,
            @NotBlank @Size(max = 100) String beneficiaryName,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @Pattern(regexp = CURRENCY) String currency,
            @Size(max = 140) String narrative
    ) {
    }

    public record ReversalRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record TransactionResponse(
            String transactionId,
            JournalType type,
            JournalStatus status,
            Channel channel,
            boolean simulated,
            BigDecimal amount,
            String currency,
            String reference,
            String narrative,
            Long accountId,
            String accountNumberMasked,
            Direction direction,
            BigDecimal balanceAfter,
            BigDecimal availableBalance,
            String counterpartyAccountMasked,
            Instant createdAt
    ) {
    }

    public record ExternalTransferResponse(
            String transferId,
            String transactionId,
            ExternalTransferStatus status,
            BigDecimal amount,
            String currency,
            Long fromAccountId,
            String fromAccountMasked,
            String beneficiaryIfsc,
            String beneficiaryAccountMasked,
            String beneficiaryName,
            BigDecimal balanceAfter,
            String failureReason,
            String railReference,
            String settlementTransactionId,
            String reversalTransactionId,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record PostingView(
            Long accountId,
            String accountNumberMasked,
            Direction direction,
            BigDecimal amount,
            BigDecimal balanceAfter
    ) {
    }

    public record JournalResponse(
            String transactionId,
            JournalType type,
            JournalStatus status,
            Channel channel,
            String reference,
            String narrative,
            String currency,
            BigDecimal amount,
            String reversalOf,
            String reversedBy,
            String createdBy,
            Instant createdAt,
            List<PostingView> postings
    ) {
    }

    public record HistoryItem(
            Long postingId,
            String transactionId,
            JournalType type,
            JournalStatus status,
            Channel channel,
            Direction direction,
            BigDecimal amount,
            String currency,
            BigDecimal balanceAfter,
            String reference,
            String narrative,
            Instant createdAt
    ) {
    }
}
