package com.nitt.orderaudit.core;

import java.math.BigDecimal;

/** Indian-system amount in words for invoices, e.g. 7875.00 -> "Rupees Seven Thousand Eight Hundred and Seventy Five Only". */
public final class AmountInWords {
    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve",
        "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};
    private AmountInWords() {}

    public static String rupees(BigDecimal amount) {
        BigDecimal a = amount.setScale(2, java.math.RoundingMode.HALF_UP);
        long rupees = a.longValue();
        int paise = a.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        StringBuilder sb = new StringBuilder("Rupees ").append(rupees == 0 ? "Zero" : words(rupees));
        if (paise > 0) sb.append(" and ").append(words(paise)).append(" Paise");
        return sb.append(" Only").toString();
    }

    private static String words(long n) {
        StringBuilder sb = new StringBuilder();
        long crore = n / 10000000; n %= 10000000;
        long lakh = n / 100000; n %= 100000;
        long thousand = n / 1000; n %= 1000;
        long hundred = n / 100; n %= 100;
        if (crore > 0) sb.append(words(crore)).append(" Crore ");
        if (lakh > 0) sb.append(two(lakh)).append(" Lakh ");
        if (thousand > 0) sb.append(two(thousand)).append(" Thousand ");
        if (hundred > 0) sb.append(ONES[(int) hundred]).append(" Hundred ");
        if (n > 0) {
            if (sb.length() > 0) sb.append("and ");
            sb.append(two(n));
        }
        return sb.toString().trim();
    }

    private static String two(long n) {
        if (n < 20) return ONES[(int) n];
        return TENS[(int) (n / 10)] + (n % 10 > 0 ? " " + ONES[(int) (n % 10)] : "");
    }
}
