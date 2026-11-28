package com.nitt.orderaudit.core;

import java.math.BigDecimal;

/** Units of measure. Each unit belongs to a family; conversion is only legal inside a family
 *  (CARTON <-> PACKET additionally needs the product's packs-per-carton). */
public enum Unit {
    KG("MASS", "1"), G("MASS", "0.001"),
    L("VOLUME", "1"), ML("VOLUME", "0.001"),
    PCS("COUNT", "1"),
    PACKET("PACK", "1"), CARTON("CARTON", "1");

    public final String family;
    public final BigDecimal factor; // size relative to the family's base unit

    Unit(String family, String factor) {
        this.family = family;
        this.factor = new BigDecimal(factor);
    }
}
