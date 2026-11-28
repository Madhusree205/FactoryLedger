package com.nitt.orderaudit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class GstCalculatorTest {
    private static BigDecimal d(String s) { return new BigDecimal(s); }

    @Test void intraStateSplitsEqually() {
        TaxSplit t = GstCalculator.tax(d("7500.00"), d("5"), false);
        assertEquals(d("187.50"), t.cgst());
        assertEquals(d("187.50"), t.sgst());
        assertEquals(d("0.00"), t.igst());
        assertEquals(d("375.00"), t.total());
    }

    @Test void interStateUsesIgst() {
        TaxSplit t = GstCalculator.tax(d("6000.00"), d("5"), true);
        assertEquals(d("0.00"), t.cgst());
        assertEquals(d("0.00"), t.sgst());
        assertEquals(d("300.00"), t.igst());
    }

    @Test void oddPaiseStillAddsUp() {
        TaxSplit t = GstCalculator.tax(d("1.00"), d("5"), false); // tax 0.05 -> 0.03 + 0.02
        assertEquals(d("0.05"), t.total());
    }

    @Test void financialYearBoundaries() {
        assertEquals("2026-27", GstCalculator.financialYear(LocalDate.of(2026, 4, 1)));
        assertEquals("2026-27", GstCalculator.financialYear(LocalDate.of(2027, 3, 31)));
        assertEquals("2025-26", GstCalculator.financialYear(LocalDate.of(2026, 3, 31)));
    }

    @Test void invoiceNumberFitsGstLimit() {
        assertEquals("INV/2026-27/0001", GstCalculator.documentNumber("INV", "2026-27", 1));
        assertEquals(16, GstCalculator.documentNumber("INV", "2026-27", 1).length());
    }
}
