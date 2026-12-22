package com.atharva.erp_telecom.reconciliation;

import java.math.BigDecimal;

/** What a check reports, before it is saved. See ReconciliationFindingEntity for the fields. */
public record Finding(
        CheckCode check,
        String recordRef,
        String billingAccountId,
        BigDecimal expected,
        BigDecimal actual,
        String message
) {
}
