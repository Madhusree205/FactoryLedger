package com.nitt.orderaudit.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class VariancePolicy {
    private VariancePolicy() {}

    /** (actual - planned) / planned * 100, two decimals. Null when nothing was planned. */
    public static BigDecimal pct(BigDecimal planned, BigDecimal actual) {
        if (planned == null || planned.signum() == 0) return null;
        return actual.subtract(planned).multiply(Money.HUNDRED).divide(planned, 2, RoundingMode.HALF_UP);
    }

    /** Flagged when the absolute variance is strictly greater than the tolerance (or unplanned usage). */
    public static boolean flagged(BigDecimal pct, BigDecimal actual, BigDecimal tolerancePct) {
        if (pct == null) return actual != null && actual.signum() != 0;
        return pct.abs().compareTo(tolerancePct) > 0;
    }
}
