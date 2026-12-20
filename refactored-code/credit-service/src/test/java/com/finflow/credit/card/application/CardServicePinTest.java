package com.finflow.credit.card.application;

import com.finflow.credit.audit.AuditService;
import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardStatus;
import com.finflow.credit.card.domain.PanVault;
import com.finflow.credit.card.dto.PinChangeResponse;
import com.finflow.credit.card.dto.PinRequest;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.common.ApiException;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.messaging.OutboxService;
import com.finflow.credit.security.AuthenticatedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CardServicePinTest {

    private static final Instant NOW = Instant.parse("2026-03-01T10:00:00Z");
    private static final Long OWNER = 42L;

    private final CardRepository cards = mock(CardRepository.class);
    private final OutboxService outbox = mock(OutboxService.class);
    private final AuditService audit = mock(AuditService.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AuthenticatedUser owner = new AuthenticatedUser(OWNER, "owner@example.com", List.of("CUSTOMER"),
            List.of("cards:read", "cards:write"), "ACTIVE");
    private CardService service;
    private Card card;

    @BeforeEach
    void setUp() {
        CreditProperties properties = new CreditProperties("Asia/Kolkata", "INR",
                new CreditProperties.Card("412345", "unit-test-pan-hmac-key-0123456789abcdef", 3, 5, 120,
                        new BigDecimal("1000000")),
                new CreditProperties.Billing(20, new BigDecimal("0.05"), new BigDecimal("200")),
                new CreditProperties.Loan(650, new BigDecimal("0.50"), new BigDecimal("0.02"), 6, 84,
                        new BigDecimal("10000"), new BigDecimal("2500000")),
                new CreditProperties.Banking(5, 10), List.of("BLOCKED"));
        service = new CardService(cards, mock(CardAccountRepository.class), mock(CardIssuanceService.class), encoder,
                outbox, audit, properties, Clock.fixed(NOW, ZoneOffset.UTC));
        PanVault vault = new PanVault("412345", "unit-test-pan-hmac-key-0123456789abcdef");
        card = new Card(7L, OWNER, vault.generate(), YearMonth.of(2031, 3), NOW);
        card.activate(NOW);
        when(cards.findByIdForUpdate(1L)).thenReturn(Optional.of(card));
    }

    @Test
    void firstPinIsStoredOnlyAsBcryptHash() {
        PinChangeResponse response = service.setPin(1L, new PinRequest(null, "2580"), owner);

        assertThat(response.result()).isEqualTo("PIN_SET");
        assertThat(card.getPinHash()).isNotEqualTo("2580").startsWith("$2");
        assertThat(encoder.matches("2580", card.getPinHash())).isTrue();
    }

    @Test
    void threeWrongCurrentPinsLockTheCard() {
        service.setPin(1L, new PinRequest(null, "2580"), owner);

        for (int attempt = 1; attempt <= 2; attempt++) {
            assertThatThrownBy(() -> service.setPin(1L, new PinRequest("0000", "1357"), owner))
                    .isInstanceOf(ApiException.class)
                    .extracting(ex -> ((ApiException) ex).getCode()).isEqualTo("INVALID_PIN");
        }
        assertThat(card.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card.getPinAttempts()).isEqualTo(2);

        assertThatThrownBy(() -> service.setPin(1L, new PinRequest("0000", "1357"), owner))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    assertThat(((ApiException) ex).getCode()).isEqualTo("PIN_LOCKED");
                    assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.LOCKED);
                });
        assertThat(card.getStatus()).isEqualTo(CardStatus.PIN_LOCKED);
        verify(outbox).creditEvent(eq("credit.card.blocked"), eq("CARD"), any(), eq(OWNER), anyMap());

        assertThatThrownBy(() -> service.setPin(1L, new PinRequest("2580", "1357"), owner))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getCode()).isEqualTo("PIN_LOCKED");
    }

    @Test
    void correctPinResetsAttemptCounter() {
        service.setPin(1L, new PinRequest(null, "2580"), owner);
        assertThatThrownBy(() -> service.setPin(1L, new PinRequest("0000", "1357"), owner))
                .isInstanceOf(ApiException.class);

        PinChangeResponse response = service.setPin(1L, new PinRequest("2580", "1357"), owner);

        assertThat(response.result()).isEqualTo("PIN_CHANGED");
        assertThat(card.getPinAttempts()).isZero();
        verify(audit).record(anyString(), eq("PIN_CHANGE"), eq("CARD"), eq(1L), eq(AuditService.SUCCESS), any());
    }

    @Test
    void weakOrMalformedPinsAreRejected() {
        assertThatThrownBy(() -> service.setPin(1L, new PinRequest(null, "1234"), owner))
                .extracting(ex -> ((ApiException) ex).getCode()).isEqualTo("WEAK_PIN");
        assertThatThrownBy(() -> service.setPin(1L, new PinRequest(null, "12a4"), owner))
                .extracting(ex -> ((ApiException) ex).getCode()).isEqualTo("INVALID_PIN_FORMAT");
    }

    @Test
    void anotherCustomerCannotSeeTheCard() {
        AuthenticatedUser stranger = new AuthenticatedUser(99L, "x@example.com", List.of("CUSTOMER"),
                List.of("cards:write"), "ACTIVE");
        assertThatThrownBy(() -> service.setPin(1L, new PinRequest(null, "2580"), stranger))
                .extracting(ex -> ((ApiException) ex).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
