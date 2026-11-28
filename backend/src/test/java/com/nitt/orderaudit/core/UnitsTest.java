package com.nitt.orderaudit.core;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class UnitsTest {
    private static BigDecimal d(String s) { return new BigDecimal(s); }

    @Test void gramsToKg() { assertEquals(d("1.200"), Units.convert(d("1200"), Unit.G, Unit.KG, null)); }
    @Test void kgToGrams() { assertEquals(d("2500.000"), Units.convert(d("2.5"), Unit.KG, Unit.G, null)); }
    @Test void mlToLitres() { assertEquals(d("0.500"), Units.convert(d("500"), Unit.ML, Unit.L, null)); }
    @Test void cartonsToPackets() { assertEquals(d("200.000"), Units.convert(d("10"), Unit.CARTON, Unit.PACKET, 20)); }
    @Test void packetsToCartons() { assertEquals(d("9.400"), Units.convert(d("188"), Unit.PACKET, Unit.CARTON, 20)); }
    @Test void sameUnitKeepsScale() { assertEquals(d("5.000"), Units.convert(d("5"), Unit.KG, Unit.KG, null)); }
    @Test void cartonNeedsPackSize() { assertThrows(IllegalArgumentException.class, () -> Units.convert(d("1"), Unit.CARTON, Unit.PACKET, null)); }
    @Test void crossFamilyRejected() { assertThrows(IllegalArgumentException.class, () -> Units.convert(d("1"), Unit.KG, Unit.L, null)); }
}
