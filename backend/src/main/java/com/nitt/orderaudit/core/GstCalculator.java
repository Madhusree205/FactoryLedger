package com.nitt.orderaudit.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

public final class GstCalculator {
    private GstCalculator() {}

    /** Tax on one invoice line. Intra-state: CGST + SGST (half each); inter-state: IGST.
     *  Total tax is rounded once; CGST gets the rounded half and SGST the remainder so the split always adds up. */
    public static TaxSplit tax(BigDecimal taxable, BigDecimal gstRate, boolean interState) {
        BigDecimal tax = Money.round2(taxable.multiply(gstRate).divide(Money.HUNDRED, 6, RoundingMode.HALF_UP));
        if (interState) return new TaxSplit(BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), tax);
        BigDecimal cgst = Money.round2(tax.divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP));
        return new TaxSplit(cgst, tax.subtract(cgst), BigDecimal.ZERO.setScale(2));
    }

    /** Indian financial year label, e.g. 2026-04-01 .. 2027-03-31 -> "2026-27". */
    public static String financialYear(LocalDate d) {
        int start = d.getMonthValue() >= 4 ? d.getYear() : d.getYear() - 1;
        return start + "-" + String.format("%02d", (start + 1) % 100);
    }

    /** GST rule: invoice number max 16 chars, letters/digits/"/"/"-" only. */
    public static String documentNumber(String prefix, String fy, int seq) {
        String no = prefix + "/" + fy + "/" + String.format("%04d", seq);
        if (no.length() > 16) throw new IllegalStateException("Document number exceeds 16 characters: " + no);
        return no;
    }
}
