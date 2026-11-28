package com.nitt.orderaudit.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** All money is BigDecimal. Amounts are rounded HALF_UP to 2 places; rates keep 4 places. */
public final class Money {
    public static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private Money() {}

    public static BigDecimal round2(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }
    public static BigDecimal round4(BigDecimal v) { return v.setScale(4, RoundingMode.HALF_UP); }
    public static BigDecimal amount(BigDecimal qty, BigDecimal rate) { return round2(qty.multiply(rate)); }
}
