package com.finflow.credit.card.domain;

import com.finflow.credit.common.Masking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;

/** Plastic/virtual card. Stores BIN + last4 + HMAC token only; PIN as BCrypt hash; CVV never. */
@Entity
@Table(name = "cards")
public class Card {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "card_account_id", nullable = false)
    private Long cardAccountId;

    @Column(name = "customer_user_id", nullable = false)
    private Long customerUserId;

    @Column(name = "pan_token", nullable = false, length = 64)
    private String panToken;

    @Column(nullable = false, length = 6)
    private String bin;

    @Column(nullable = false, length = 4)
    private String last4;

    @Column(name = "expiry_month", nullable = false)
    private int expiryMonth;

    @Column(name = "expiry_year", nullable = false)
    private int expiryYear;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 16)
    private CardStatus status;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "block_type", length = 16)
    private BlockType blockType;

    @Column(name = "block_reason", length = 255)
    private String blockReason;

    @Column(name = "pin_hash", length = 100)
    private String pinHash;

    @Column(name = "pin_attempts", nullable = false)
    private int pinAttempts;

    @Column(name = "pin_set_at")
    private Instant pinSetAt;

    @Column(name = "activated_at")
    private Instant activatedAt;

    @Column(name = "replaced_by_card_id")
    private Long replacedByCardId;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Card() {
    }

    public Card(Long cardAccountId, Long customerUserId, PanVault.GeneratedPan pan, YearMonth expiry, Instant now) {
        this.cardAccountId = cardAccountId;
        this.customerUserId = customerUserId;
        this.panToken = pan.token();
        this.bin = pan.bin();
        this.last4 = pan.last4();
        this.expiryMonth = expiry.getMonthValue();
        this.expiryYear = expiry.getYear();
        this.status = CardStatus.ISSUED;
        this.pinAttempts = 0;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public boolean isExpired(LocalDate today) {
        return YearMonth.of(expiryYear, expiryMonth).isBefore(YearMonth.from(today));
    }

    public boolean matchesActivationDetails(String last4, int expiryMonth, int expiryYear) {
        return this.last4.equals(last4) && this.expiryMonth == expiryMonth && this.expiryYear == expiryYear;
    }

    public void activate(Instant now) {
        this.status = CardStatus.ACTIVE;
        this.activatedAt = now;
        this.updatedAt = now;
    }

    public boolean hasPin() {
        return pinHash != null;
    }

    public void setPin(String hash, Instant now) {
        this.pinHash = hash;
        this.pinAttempts = 0;
        this.pinSetAt = now;
        this.updatedAt = now;
    }

    /** Returns true when this failure locked the PIN. */
    public boolean registerFailedPinAttempt(int maxAttempts, Instant now) {
        this.pinAttempts++;
        this.updatedAt = now;
        if (pinAttempts >= maxAttempts) {
            this.status = CardStatus.PIN_LOCKED;
            return true;
        }
        return false;
    }

    /** Employee reset: clears the lock and the PIN so the customer sets a fresh one. */
    public void unlockPin(Instant now) {
        this.status = CardStatus.ACTIVE;
        this.pinHash = null;
        this.pinAttempts = 0;
        this.updatedAt = now;
    }

    public void block(BlockType type, String reason, Instant now) {
        this.status = CardStatus.BLOCKED;
        this.blockType = type;
        this.blockReason = reason;
        this.updatedAt = now;
    }

    public void unblock(int maxPinAttempts, Instant now) {
        if (activatedAt == null) {
            this.status = CardStatus.ISSUED;
        } else if (pinAttempts >= maxPinAttempts) {
            this.status = CardStatus.PIN_LOCKED;
        } else {
            this.status = CardStatus.ACTIVE;
        }
        this.blockType = null;
        this.blockReason = null;
        this.updatedAt = now;
    }

    public void replacedBy(Long cardId, Instant now) {
        this.replacedByCardId = cardId;
        this.updatedAt = now;
    }

    public boolean isPermanentlyBlocked() {
        return status == CardStatus.CLOSED || (status == CardStatus.BLOCKED && blockType != null && blockType.permanent());
    }

    public String maskedPan() {
        return Masking.panFromParts(bin, last4);
    }

    public Long getId() {
        return id;
    }

    public Long getCardAccountId() {
        return cardAccountId;
    }

    public Long getCustomerUserId() {
        return customerUserId;
    }

    public String getLast4() {
        return last4;
    }

    public int getExpiryMonth() {
        return expiryMonth;
    }

    public int getExpiryYear() {
        return expiryYear;
    }

    public CardStatus getStatus() {
        return status;
    }

    public BlockType getBlockType() {
        return blockType;
    }

    public String getPinHash() {
        return pinHash;
    }

    public int getPinAttempts() {
        return pinAttempts;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }

    public Long getReplacedByCardId() {
        return replacedByCardId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
