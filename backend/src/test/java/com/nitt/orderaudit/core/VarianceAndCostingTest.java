package com.nitt.orderaudit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** The section 5 benchmark numbers, computed with the same classes the services use. */
class VarianceAndCostingTest {
    private static BigDecimal d(String s) { return new BigDecimal(s); }
    private static final BigDecimal TOL = d("3");

    @Test void oilVarianceIsPlusFivePercentAndFlagged() {
        BigDecimal pct = VariancePolicy.pct(d("10"), d("10.5"));
        assertEquals(d("5.00"), pct);
        assertTrue(VariancePolicy.flagged(pct, d("10.5"), TOL));
    }

    @Test void yieldVarianceIsMinusSixPercentAndFlagged() {
        BigDecimal pct = VariancePolicy.pct(d("200"), d("188"));
        assertEquals(d("-6.00"), pct);
        assertTrue(VariancePolicy.flagged(pct, d("188"), TOL));
    }

    @Test void exactlyAtToleranceIsNotFlagged() {
        BigDecimal pct = VariancePolicy.pct(d("200"), d("194")); // pouches: -3.00%
        assertEquals(d("-3.00"), pct);
        assertFalse(VariancePolicy.flagged(pct, d("194"), TOL));
    }

    @Test void cartonsMinusTenPercentFlagged() {
        BigDecimal pct = VariancePolicy.pct(d("10"), d("9"));
        assertEquals(d("-10.00"), pct);
        assertTrue(VariancePolicy.flagged(pct, d("9"), TOL));
    }

    @Test void unplannedUsageIsFlagged() {
        assertTrue(VariancePolicy.flagged(VariancePolicy.pct(d("0"), d("2")), d("2"), TOL));
    }

    @Test void weightedAverageFlour() {
        // 100 kg @ 42 + 60 kg @ 45 = 6900 / 160
        assertEquals(d("43.1250"), CostingCalculator.weightedAverage(d("100"), d("42"), d("60"), d("45")));
    }

    @Test void benchmarkCostPerPacket() {
        BigDecimal flour = Money.amount(d("40"), d("43.1250"));   // 1725.00
        BigDecimal oil = Money.amount(d("10.5"), d("140"));       // 1470.00
        BigDecimal spice = Money.amount(d("1.2"), d("200"));      //  240.00
        BigDecimal pouches = Money.amount(d("194"), d("2.50"));   //  485.00
        BigDecimal cartons = Money.amount(d("9"), d("15"));       //  135.00
        BigDecimal materials = flour.add(oil).add(spice).add(pouches).add(cartons);
        assertEquals(d("4055.00"), materials);
        BigDecimal total = materials.add(d("1200")).add(d("600"));
        assertEquals(d("5855.00"), total);
        BigDecimal cpp = CostingCalculator.costPerPacket(total, d("188"));
        assertEquals(d("31.1436"), cpp);
        assertEquals(d("31.14"), Money.round2(cpp));
    }

    @Test void noGoodPacketsMeansNoCost() { assertNull(CostingCalculator.costPerPacket(d("100"), BigDecimal.ZERO)); }
}
