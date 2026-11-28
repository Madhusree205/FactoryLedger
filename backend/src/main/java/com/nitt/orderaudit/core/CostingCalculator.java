package com.nitt.orderaudit.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class CostingCalculator {
    private CostingCalculator() {}

    /** Moving weighted-average rate after a receipt. */
    public static BigDecimal weightedAverage(BigDecimal curQty, BigDecimal curRate, BigDecimal inQty, BigDecimal inRate) {
        BigDecimal newQty = curQty.add(inQty);
        if (newQty.signum() <= 0) return Money.round4(inRate);
        BigDecimal value = curQty.max(BigDecimal.ZERO).multiply(curRate).add(inQty.multiply(inRate));
        BigDecimal base = curQty.max(BigDecimal.ZERO).add(inQty);
        return value.divide(base, 4, RoundingMode.HALF_UP);
    }

    /** Run cost / good packets. Overheads are absorbed entirely by the good packets of the run. */
    public static BigDecimal costPerPacket(BigDecimal totalCost, BigDecimal goodPackets) {
        if (goodPackets == null || goodPackets.signum() <= 0) return null;
        return totalCost.divide(goodPackets, 4, RoundingMode.HALF_UP);
    }
}
