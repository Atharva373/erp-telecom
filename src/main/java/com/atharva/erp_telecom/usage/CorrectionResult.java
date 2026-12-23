package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.MediationStatus;

import java.math.BigDecimal;

/**
 * What a correction changed. After a cancel, version and status are those of the cancelled charge and newAmount
 * is 0. creditNoteNumber is NULL when the old charge was not on an invoice. Status RATED means the old charge is reversed but the new one is not in the ledger yet; postingProblem
 * says why, and the stuck usage retry posts it later.
 */
public record CorrectionResult(String sourceSystem, String eventId, int version, MediationStatus status,
                               BigDecimal oldAmount, BigDecimal newAmount, String creditNoteNumber,
                               String postingProblem) {
}
