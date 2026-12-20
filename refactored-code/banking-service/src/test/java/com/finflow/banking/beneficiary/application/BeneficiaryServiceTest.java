package com.finflow.banking.beneficiary.application;

import com.finflow.banking.account.application.AccountService;
import com.finflow.banking.account.domain.Account;
import com.finflow.banking.account.domain.AccountType;
import com.finflow.banking.account.persistence.AccountLocker;
import com.finflow.banking.audit.AuditService;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.AddBeneficiaryRequest;
import com.finflow.banking.beneficiary.api.BeneficiaryDtos.PayBeneficiaryRequest;
import com.finflow.banking.beneficiary.domain.Beneficiary;
import com.finflow.banking.beneficiary.persistence.BeneficiaryRepository;
import com.finflow.banking.common.BankingException;
import com.finflow.banking.idempotency.IdempotentResult;
import com.finflow.banking.security.AuthenticatedUser;
import com.finflow.banking.transaction.api.dto.TransactionDtos.ExternalTransferRequest;
import com.finflow.banking.transaction.application.TransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BeneficiaryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-20T10:00:00Z");

    @Mock private AccountService accountService;
    @Mock private AccountLocker accountLocker;
    @Mock private BeneficiaryRepository beneficiaries;
    @Mock private TransactionService transactionService;
    @Mock private AuditService audit;

    private BeneficiaryService service;
    private Account account;
    private AuthenticatedUser caller;

    @BeforeEach
    void setUp() throws Exception {
        service = new BeneficiaryService(accountService, accountLocker, beneficiaries, transactionService, audit,
                Clock.fixed(NOW, ZoneOffset.UTC));
        account = Account.openCustomerAccount("501234567890", 9L, AccountType.SAVINGS, "INR",
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("50000"), NOW);
        Field id = Account.class.getDeclaredField("id");
        id.setAccessible(true);
        id.set(account, 7L);
        caller = new AuthenticatedUser(9L, "customer@finflow.test", List.of(), List.of("accounts:write"), "ACTIVE");
    }

    @Test
    void rejectsAPayeeThatIsTheSameAccount() {
        when(accountService.requireAccessible(caller, 7L)).thenReturn(account);
        when(accountLocker.lock(7L)).thenReturn(account);

        assertThatThrownBy(() -> service.add(caller, 7L, new AddBeneficiaryRequest(
                "Self", "Me", "HDFC0001234", "501234567890")))
                .isInstanceOf(BankingException.class)
                .extracting(ex -> ((BankingException) ex).code())
                .isEqualTo("SAME_ACCOUNT");
        verify(beneficiaries, never()).saveAndFlush(any());
    }

    @Test
    void stopsAtTwentyPayees() {
        when(accountService.requireAccessible(caller, 7L)).thenReturn(account);
        when(accountLocker.lock(7L)).thenReturn(account);
        when(beneficiaries.countByAccountId(7L)).thenReturn(20L);

        assertThatThrownBy(() -> service.add(caller, 7L, new AddBeneficiaryRequest(
                "Rent", "Landlord", "HDFC0001234", "123456789012")))
                .isInstanceOf(BankingException.class)
                .extracting(ex -> ((BankingException) ex).code())
                .isEqualTo("BENEFICIARY_LIMIT");
    }

    @Test
    void payUsesTheSavedPayeeOnTheExistingExternalTransfer() {
        when(accountService.requireAccessible(caller, 7L)).thenReturn(account);
        Beneficiary payee = new Beneficiary(7L, "Rent", "Landlord", "123456789012", "HDFC0001234", NOW);
        when(beneficiaries.findByIdAndAccountId(3L, 7L)).thenReturn(Optional.of(payee));
        when(transactionService.externalTransfer(any(), any(), any()))
                .thenReturn(new IdempotentResult<>(201, null, false));

        service.pay(caller, 7L, 3L, "pay-rent-1",
                new PayBeneficiaryRequest(new BigDecimal("1500.00"), "INR", null));

        ArgumentCaptor<ExternalTransferRequest> request = ArgumentCaptor.forClass(ExternalTransferRequest.class);
        verify(transactionService).externalTransfer(org.mockito.ArgumentMatchers.eq(caller),
                org.mockito.ArgumentMatchers.eq("pay-rent-1"), request.capture());
        assertThat(request.getValue().fromAccountNumber()).isEqualTo("501234567890");
        assertThat(request.getValue().beneficiaryAccountNumber()).isEqualTo("123456789012");
        assertThat(request.getValue().beneficiaryIfsc()).isEqualTo("HDFC0001234");
        assertThat(request.getValue().beneficiaryName()).isEqualTo("Landlord");
        assertThat(request.getValue().narrative()).isEqualTo("Pay Rent");
        assertThat(request.getValue().amount()).isEqualByComparingTo("1500.00");
    }
}
