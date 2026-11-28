package com.nitt.orderaudit.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class Units {
    public static final int QTY_SCALE = 3;
    private Units() {}

    /** Convert a quantity between units. packsPerCarton is only needed for CARTON <-> PACKET. */
    public static BigDecimal convert(BigDecimal qty, Unit from, Unit to, Integer packsPerCarton) {
        if (from == to) return qty.setScale(QTY_SCALE, RoundingMode.HALF_UP);
        if (from.family.equals(to.family)) {
            return qty.multiply(from.factor).divide(to.factor, QTY_SCALE, RoundingMode.HALF_UP);
        }
        boolean cartonPacket = (from == Unit.CARTON && to == Unit.PACKET) || (from == Unit.PACKET && to == Unit.CARTON);
        if (cartonPacket) {
            if (packsPerCarton == null || packsPerCarton <= 0)
                throw new IllegalArgumentException("packs-per-carton is not defined for this product");
            BigDecimal per = BigDecimal.valueOf(packsPerCarton);
            return from == Unit.CARTON
                    ? qty.multiply(per).setScale(QTY_SCALE, RoundingMode.HALF_UP)
                    : qty.divide(per, QTY_SCALE, RoundingMode.HALF_UP);
        }
        throw new IllegalArgumentException("Cannot convert " + from + " to " + to);
    }

    public static Unit parse(String code) {
        try {
            return Unit.valueOf(code.trim().toUpperCase());
        } catch (Exception e) {
            throw new IllegalArgumentException("Unknown unit: " + code);
        }
    }
}
