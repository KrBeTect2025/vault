package com.vault.common;

/**
 * Money is always a {@code long} number of paise. This class only formats it
 * for people, using Indian digit grouping: 10000000 paise is "₹1,00,000.00".
 */
public final class Money {

    private Money() {
    }

    public static String format(long paise) {
        return withSymbol(paise, "₹");
    }

    /** "Rs 1,00,000.00", for places whose font has no rupee sign (the PDF statement). */
    public static String formatAscii(long paise) {
        return withSymbol(paise, "Rs ");
    }

    private static String withSymbol(long paise, String symbol) {
        String sign = paise < 0 ? "-" : "";
        long abs = Math.abs(paise);
        return sign + symbol + groupIndian(abs / 100) + "." + String.format("%02d", abs % 100);
    }

    /** 1234567 becomes "12,34,567": the last three digits, then groups of two. */
    static String groupIndian(long rupees) {
        String digits = Long.toString(rupees);
        if (digits.length() <= 3) {
            return digits;
        }
        String last3 = digits.substring(digits.length() - 3);
        StringBuilder head = new StringBuilder(digits.substring(0, digits.length() - 3));
        for (int i = head.length() - 2; i > 0; i -= 2) {
            head.insert(i, ',');
        }
        return head + "," + last3;
    }
}
