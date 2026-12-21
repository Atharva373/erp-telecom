package com.atharva.erp_telecom.mediation;

public enum MediationStatus {
    /** Rated and committed; journal not yet confirmed. Redelivery resumes posting from here. */
    RATED,
    /** Journal exists and its id is stored on the row. */
    POSTED,
    /** Amount rounded to 0.00; nothing to post. */
    ZERO_RATED,
    /** Included on an invoice; billedInvoiceId says which. Set in the same transaction that saves the invoice. */
    BILLED
}
