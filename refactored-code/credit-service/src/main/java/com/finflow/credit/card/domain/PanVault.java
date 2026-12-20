package com.finflow.credit.card.domain;

import com.finflow.credit.config.CreditProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Simulated card vault. Generates a 16-digit Luhn-valid PAN under the configured Visa-range BIN (4xxxxx) and derives
 * an HMAC-SHA256 token. Only BIN, last4 and the token are persisted; the PAN itself never leaves this call stack and
 * is never logged or returned. No CVV is generated.
 */
@Component
public class PanVault {

    public record GeneratedPan(String bin, String last4, String token) {
    }

    private static final int PAN_LENGTH = 16;

    private final String bin;
    private final byte[] hmacKey;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public PanVault(CreditProperties properties) {
        this(properties.card().bin(), properties.card().panHmacKey());
    }

    public PanVault(String bin, String hmacKey) {
        if (bin == null || !bin.matches("^4\\d{5}$")) {
            throw new IllegalStateException("finflow.lending.card.bin must be a 6-digit BIN starting with 4");
        }
        if (hmacKey == null || hmacKey.length() < 32) {
            throw new IllegalStateException("CARD_PAN_HMAC_KEY must be at least 32 characters");
        }
        this.bin = bin;
        this.hmacKey = hmacKey.getBytes(StandardCharsets.UTF_8);
    }

    public GeneratedPan generate() {
        String pan = newPan();
        return new GeneratedPan(bin, pan.substring(PAN_LENGTH - 4), token(pan));
    }

    /** Deterministic token so a presented PAN can be matched without storing it. */
    public String token(String pan) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(hmacKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(pan.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC unavailable", ex);
        }
    }

    /** Package-private so unit tests can assert Luhn validity; production code only sees {@link GeneratedPan}. */
    String newPan() {
        StringBuilder payload = new StringBuilder(bin);
        while (payload.length() < PAN_LENGTH - 1) {
            payload.append(random.nextInt(10));
        }
        return payload.toString() + Luhn.checkDigit(payload.toString());
    }
}
