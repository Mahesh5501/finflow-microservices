package com.finflow.banking.account.application;

import com.finflow.banking.account.domain.AccountType;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.function.Predicate;

/**
 * 12-digit account numbers: 2-digit type prefix (50 savings, 60 current, 90 GL) + 9 random digits + Luhn check digit.
 */
@Component
public class AccountNumberGenerator {

    public static final int LENGTH = 12;
    static final int MAX_ATTEMPTS = 20;
    private static final int RANDOM_DIGITS = LENGTH - 3;

    private final SecureRandom random = new SecureRandom();

    /** Generates a number for which {@code exists} returns false, retrying on collision. */
    public String generateUnique(AccountType type, Predicate<String> exists) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String candidate = generate(type);
            if (!exists.test(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not allocate a unique account number after " + MAX_ATTEMPTS + " attempts");
    }

    public String generate(AccountType type) {
        StringBuilder body = new StringBuilder(type.numberPrefix());
        for (int i = 0; i < RANDOM_DIGITS; i++) {
            body.append(random.nextInt(10));
        }
        return body.append(luhnCheckDigit(body)).toString();
    }

    public static int luhnCheckDigit(CharSequence body) {
        int sum = 0;
        boolean doubleIt = true;
        for (int i = body.length() - 1; i >= 0; i--) {
            int digit = Character.digit(body.charAt(i), 10);
            if (digit < 0) {
                throw new IllegalArgumentException("Non-digit in account number body");
            }
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return (10 - (sum % 10)) % 10;
    }

    public static boolean isValid(String accountNumber) {
        if (accountNumber == null || accountNumber.length() != LENGTH || !accountNumber.chars().allMatch(Character::isDigit)) {
            return false;
        }
        int expected = luhnCheckDigit(accountNumber.substring(0, LENGTH - 1));
        return expected == Character.digit(accountNumber.charAt(LENGTH - 1), 10);
    }
}
