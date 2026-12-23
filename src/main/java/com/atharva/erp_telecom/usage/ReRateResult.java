package com.atharva.erp_telecom.usage;

import java.math.BigDecimal;
import java.util.List;

/**
 * What a bulk re-rate did.
 *
 * @param corrected  charges that have the new price now
 * @param difference what those corrections changed in money
 * @param notPosted  corrected charges that are not in the ledger yet; the stuck usage retry posts them
 * @param failed     charges left as they were; check C2 keeps reporting them
 * @param failures   the reason for the first failures, at most {@link #MAX_FAILURES}
 */
public record ReRateResult(int corrected, BigDecimal difference, int notPosted, int failed, List<Failure> failures) {

    static final int MAX_FAILURES = 20;

    public record Failure(String sourceSystem, String eventId, String reason) {
    }
}
