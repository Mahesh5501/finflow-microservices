package com.finflow.banking.account.application;

import com.finflow.banking.account.domain.AccountType;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountNumberGeneratorTest {

    private final AccountNumberGenerator generator = new AccountNumberGenerator();

    @RepeatedTest(50)
    void generatedNumbersHaveTypePrefixLengthAndValidLuhn() {
        String savings = generator.generate(AccountType.SAVINGS);
        String current = generator.generate(AccountType.CURRENT);

        assertThat(savings).hasSize(12).startsWith("50").matches("\\d{12}");
        assertThat(current).hasSize(12).startsWith("60");
        assertThat(AccountNumberGenerator.isValid(savings)).isTrue();
        assertThat(AccountNumberGenerator.isValid(current)).isTrue();
    }

    @Test
    void knownLuhnCheckDigits() {
        // Classic Luhn reference value 7992739871 -> check digit 3.
        assertThat(AccountNumberGenerator.luhnCheckDigit("7992739871")).isEqualTo(3);
        // Seeded GL accounts (V2 migration).
        assertThat(AccountNumberGenerator.isValid("900000000019")).isTrue();
        assertThat(AccountNumberGenerator.isValid("900000000084")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"900000000018", "50123456789", "5012345678901", "50123456789a", ""})
    void rejectsInvalidNumbers(String candidate) {
        assertThat(AccountNumberGenerator.isValid(candidate)).isFalse();
    }

    @Test
    void singleDigitTypoIsDetected() {
        String number = generator.generate(AccountType.SAVINGS);
        char[] chars = number.toCharArray();
        chars[5] = chars[5] == '9' ? '0' : (char) (chars[5] + 1);
        assertThat(AccountNumberGenerator.isValid(new String(chars))).isFalse();
    }

    @Test
    void retriesUntilUnique() {
        AtomicInteger calls = new AtomicInteger();
        String number = generator.generateUnique(AccountType.SAVINGS, candidate -> calls.incrementAndGet() < 3);
        assertThat(calls.get()).isEqualTo(3);
        assertThat(AccountNumberGenerator.isValid(number)).isTrue();
    }

    @Test
    void failsAfterMaxAttempts() {
        assertThatThrownBy(() -> generator.generateUnique(AccountType.CURRENT, candidate -> true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void numbersAreReasonablyUnique() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            seen.add(generator.generate(AccountType.SAVINGS));
        }
        assertThat(seen).hasSizeGreaterThan(1990);
    }
}
