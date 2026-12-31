package com.atharva.erp_telecom.mediation;

/**
 * Charges whose price differs from the price table.
 *
 * @param total    all of them, without reversed ones
 * @param invoiced those already on an invoice; correcting one issues a credit note
 */
public record AffectedCharges(long total, long invoiced) {
}
