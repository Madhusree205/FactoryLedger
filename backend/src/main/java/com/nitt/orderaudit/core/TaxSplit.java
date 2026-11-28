package com.nitt.orderaudit.core;

import java.math.BigDecimal;

public record TaxSplit(BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {
    public BigDecimal total() { return cgst.add(sgst).add(igst); }
}
