package com.finflow.credit.it;

import com.finflow.credit.card.application.CardTransactionService;
import com.finflow.credit.card.dto.CardResponse;
import com.finflow.credit.card.dto.PurchaseRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardTransactionRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DuplicateCardTransactionIT extends AbstractIntegrationTest {

    @Autowired
    private CardTransactionService transactions;
    @Autowired
    private CardTransactionRepository transactionRepository;
    @Autowired
    private CardAccountRepository accounts;

    @Test
    void sameMerchantReferenceIsPostedExactlyOnce() {
        AuthenticatedUser customer = newCustomer();
        CardResponse card = activeCard(customer, new BigDecimal("50000"));
        PurchaseRequest purchase = new PurchaseRequest(new BigDecimal("2500.00"), "INR", "Electronics Hub", "5732",
                "ORDER-DUP-1", "Headphones");

        CardTransactionService.PostingResult first = transactions.purchase(card.id(), purchase, customer);
        CardTransactionService.PostingResult second = transactions.purchase(card.id(), purchase, customer);

        assertThat(first.created()).isTrue();
        assertThat(second.created()).isFalse();
        assertThat(second.transaction().id()).isEqualTo(first.transaction().id());
        assertThat(second.transaction().duplicate()).isTrue();
        assertThat(transactionRepository.countByCardAccountIdAndMerchantReference(card.cardAccountId(), "ORDER-DUP-1"))
                .isEqualTo(1);
        assertThat(accounts.findById(card.cardAccountId()).orElseThrow().getOutstanding())
                .isEqualByComparingTo("2500.00");
    }

    @Test
    void reusingAMerchantReferenceWithADifferentAmountConflicts() {
        AuthenticatedUser customer = newCustomer();
        CardResponse card = activeCard(customer, new BigDecimal("50000"));
        transactions.purchase(card.id(), new PurchaseRequest(new BigDecimal("100.00"), "INR", "Cafe", "5814",
                "ORDER-DUP-2", null), customer);

        assertThatThrownBy(() -> transactions.purchase(card.id(), new PurchaseRequest(new BigDecimal("999.00"), "INR",
                "Cafe", "5814", "ORDER-DUP-2", null), customer))
                .isInstanceOf(ApiException.class);
        assertThat(accounts.findById(card.cardAccountId()).orElseThrow().getOutstanding())
                .isEqualByComparingTo("100.00");
    }
}
