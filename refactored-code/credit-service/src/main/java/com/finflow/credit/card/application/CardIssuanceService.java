package com.finflow.credit.card.application;

import com.finflow.credit.card.domain.Card;
import com.finflow.credit.card.domain.CardAccount;
import com.finflow.credit.card.domain.CardApplication;
import com.finflow.credit.card.domain.PanVault;
import com.finflow.credit.card.persistence.CardAccountRepository;
import com.finflow.credit.card.persistence.CardRepository;
import com.finflow.credit.config.CreditProperties;
import com.finflow.credit.common.Times;
import com.finflow.credit.messaging.OutboxService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;

/** Opens the card account and issues plastics. The generated PAN is discarded after tokenisation. */
@Service
public class CardIssuanceService {

    private static final int MAX_TOKEN_COLLISION_RETRIES = 5;

    private final CardAccountRepository accounts;
    private final CardRepository cards;
    private final PanVault panVault;
    private final OutboxService outbox;
    private final CreditProperties properties;
    private final Clock clock;

    public CardIssuanceService(CardAccountRepository accounts, CardRepository cards, PanVault panVault,
                               OutboxService outbox, CreditProperties properties, Clock clock) {
        this.accounts = accounts;
        this.cards = cards;
        this.panVault = panVault;
        this.outbox = outbox;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Card openAccountAndIssue(CardApplication application, Instant now) {
        CardAccount account = accounts.save(new CardAccount(application.getCustomerUserId(), application.getId(),
                application.getProductTier(), application.getCurrency(), application.getApprovedLimit(),
                Times.today(clock), now));
        application.linkAccount(account.getId(), now);
        return issueCard(account, false, now);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Card issueCard(CardAccount account, boolean replacement, Instant now) {
        PanVault.GeneratedPan pan = panVault.generate();
        int attempts = 0;
        while (cards.existsByPanToken(pan.token())) {
            if (++attempts >= MAX_TOKEN_COLLISION_RETRIES) {
                throw new IllegalStateException("Unable to generate a unique card number");
            }
            pan = panVault.generate();
        }
        YearMonth expiry = YearMonth.from(Times.today(clock)).plusYears(properties.card().validityYears());
        Card card = cards.save(new Card(account.getId(), account.getCustomerUserId(), pan, expiry, now));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("cardId", card.getId());
        payload.put("cardAccountId", account.getId());
        payload.put("cardLast4", card.getLast4());
        payload.put("productTier", account.getProductTier().name());
        payload.put("creditLimit", account.getCreditLimit());
        payload.put("currency", account.getCurrency());
        payload.put("replacement", replacement);
        outbox.creditEvent("credit.card.issued", "CARD", card.getId(), account.getCustomerUserId(), payload);
        return card;
    }

    /** cardLast4 for events: the newest card on the account (a replacement supersedes a lost card). */
    public String currentLast4(Long cardAccountId) {
        return cards.findFirstByCardAccountIdOrderByIdDesc(cardAccountId).map(Card::getLast4).orElse("0000");
    }
}
