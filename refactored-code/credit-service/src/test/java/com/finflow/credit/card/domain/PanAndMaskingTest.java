package com.finflow.credit.card.domain;

import com.finflow.credit.common.Masking;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PanAndMaskingTest {

    private static final String KEY = "unit-test-pan-hmac-key-0123456789abcdef";

    @Test
    void luhnValidatesKnownNumbers() {
        assertThat(Luhn.isValid("4111111111111111")).isTrue();
        assertThat(Luhn.isValid("4111111111111112")).isFalse();
        assertThat(Luhn.checkDigit("411111111111111")).isEqualTo(1);
    }

    @RepeatedTest(20)
    void generatedPansAreLuhnValidVisaNumbersOnTheBin() {
        PanVault vault = new PanVault("412345", KEY);
        String pan = vault.newPan();

        assertThat(pan).hasSize(16).startsWith("412345").matches("\\d{16}");
        assertThat(Luhn.isValid(pan)).isTrue();
    }

    @Test
    void generatedPanExposesOnlyLast4AndHmacToken() {
        PanVault vault = new PanVault("412345", KEY);
        PanVault.GeneratedPan generated = vault.generate();

        assertThat(generated.last4()).matches("\\d{4}");
        assertThat(generated.token()).matches("[0-9a-f]{64}");
        assertThat(vault.token("4111111111111111")).isEqualTo(vault.token("4111111111111111"));
        assertThat(new PanVault("412345", KEY + "x").token("4111111111111111"))
                .isNotEqualTo(vault.token("4111111111111111"));
    }

    @Test
    void vaultRejectsBadConfiguration() {
        assertThatThrownBy(() -> new PanVault("512345", KEY)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PanVault("412345", "short")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void maskingNeverRevealsTheMiddleDigits() {
        assertThat(Masking.pan("4111111111111111")).isEqualTo("411111******1111");
        assertThat(Masking.pan("4111 1111 1111 1111")).isEqualTo("411111******1111");
        assertThat(Masking.panFromParts("412345", "9876")).isEqualTo("412345******9876");
        assertThat(Masking.account("501234567890")).isEqualTo("********7890");
        assertThat(Masking.email("john@domain.com")).isEqualTo("j***@d***.com");
    }

    @Test
    void weakPinsAreDetected() {
        assertThat(PinPolicy.isWeak("1111")).isTrue();
        assertThat(PinPolicy.isWeak("1234")).isTrue();
        assertThat(PinPolicy.isWeak("9876")).isTrue();
        assertThat(PinPolicy.isWeak("2580")).isFalse();
    }
}
