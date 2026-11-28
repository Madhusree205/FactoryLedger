package com.nitt.orderaudit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class AmountInWordsTest {
    @Test void benchmarkInvoice() {
        assertEquals("Rupees Seven Thousand Eight Hundred and Seventy Five Only", AmountInWords.rupees(new BigDecimal("7875.00")));
    }
    @Test void withPaise() {
        assertEquals("Rupees One Hundred and Five and Fifty Paise Only", AmountInWords.rupees(new BigDecimal("105.50")));
    }
    @Test void lakhs() {
        assertEquals("Rupees One Lakh Twenty Three Thousand Four Hundred and Fifty Six Only", AmountInWords.rupees(new BigDecimal("123456")));
    }
}
