package com.vault.user;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Normalises how people type emails and Indian mobile numbers, so
 * "+91 98765-43210" and "9876543210" are the same phone, and
 * "Bob@Mail.com" and "bob@mail.com" the same email.
 */
public final class Contacts {

    private static final Pattern MOBILE = Pattern.compile("[6-9]\\d{9}");

    private Contacts() {
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** Ten digits starting 6-9, or empty if it isn't a valid Indian mobile number. */
    public static Optional<String> normalizePhone(String phone) {
        String digits = phone.replaceAll("\\D", "");
        if (digits.length() == 12 && digits.startsWith("91")) {
            digits = digits.substring(2);
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        return MOBILE.matcher(digits).matches() ? Optional.of(digits) : Optional.empty();
    }

    public static boolean looksLikeEmail(String text) {
        return text.contains("@");
    }
}
