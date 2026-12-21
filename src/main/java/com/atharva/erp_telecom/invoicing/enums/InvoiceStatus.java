package com.atharva.erp_telecom.invoicing.enums;

public enum InvoiceStatus {
    CREATED,
    DRAFT,
    FAILED,
    DUE,
    OVERDUE,
    PAID,
    CANCELLED,
    // Usage invoices (slice 2). ISSUED = saved with its BILLED usage, journal not yet confirmed;
    // a re-run posts ISSUED invoices first. POSTED = the INVOICE_GENERATED journal exists.
    ISSUED,
    POSTED
}
