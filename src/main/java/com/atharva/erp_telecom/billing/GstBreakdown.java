package com.atharva.erp_telecom.billing;

import java.math.BigDecimal;

/**
 * GST on one invoice. Either CGST + SGST (intra-state) or IGST (inter-state) is non-zero, never
 * both. {@code total} always equals cgst + sgst + igst.
 */
public record GstBreakdown(BigDecimal cgst, BigDecimal sgst, BigDecimal igst) {

    public BigDecimal total() {
        return cgst.add(sgst).add(igst);
    }

    public boolean intraState() {
        return igst.signum() == 0;
    }
}
