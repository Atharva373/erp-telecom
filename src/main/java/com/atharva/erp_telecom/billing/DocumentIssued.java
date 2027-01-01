package com.atharva.erp_telecom.billing;

/**
 * An invoice or credit note is final and in the ledger. Published inside the transaction that says so: whoever listens
 * notes its work in the same transaction, or nothing is saved.
 */
public record DocumentIssued(DocumentKind kind, String number, Long financeProfileId) {
}
