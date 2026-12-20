package com.finflow.credit.card.domain;

public final class Luhn {

    private Luhn() {
    }

    /** Check digit to append to {@code payload} (digits only) so the full number passes the Luhn check. */
    public static int checkDigit(String payload) {
        int sum = 0;
        boolean doubleIt = true;
        for (int i = payload.length() - 1; i >= 0; i--) {
            int digit = digit(payload.charAt(i));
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

    public static boolean isValid(String number) {
        if (number == null || number.length() < 2 || !number.chars().allMatch(Character::isDigit)) {
            return false;
        }
        int expected = checkDigit(number.substring(0, number.length() - 1));
        return expected == digit(number.charAt(number.length() - 1));
    }

    private static int digit(char c) {
        if (c < '0' || c > '9') {
            throw new IllegalArgumentException("Non-digit in card number");
        }
        return c - '0';
    }
}
