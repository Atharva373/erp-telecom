package com.atharva.erp_telecom.usage;

import java.math.BigDecimal;
import java.util.List;

/**
 * What a bulk re-rate would do. Nothing has changed yet.
 *
 * @param charges       charges it would correct
 * @param oldAmount     what those charges cost now
 * @param newAmount     what they would cost
 * @param difference    newAmount minus oldAmount: positive means the customers pay more
 * @param notPosted     charges with an old price that are not in the ledger yet; retry stuck usage first
 * @param invoicedTotal charges with an old price that are on an invoice; the re-rate leaves them alone
 * @param invoiced      the first of those, at most {@link #MAX_INVOICED}; each needs its own correction
 */
public record ReRatePreview(int charges, BigDecimal oldAmount, BigDecimal newAmount, BigDecimal difference,
                            int notPosted, int invoicedTotal, List<Invoiced> invoiced) {

    static final int MAX_INVOICED = 100;

    public record Invoiced(String sourceSystem, String eventId, int version, BigDecimal oldAmount, BigDecimal newAmount) {
    }
}
