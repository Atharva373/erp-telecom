package com.atharva.erp_telecom.reconciliation;

/** The nine checks of the slice 3 design, in the order money flows, and the two for fees of slice 7. */
public enum CheckCode {
    C1_REJECTED_USAGE(Severity.ERROR),
    C2_RATING(Severity.ERROR),
    C3_CONFLICTING_PAYLOAD(Severity.WARNING),
    C4_RATED_NOT_POSTED(Severity.ERROR),
    C5_USAGE_JOURNAL(Severity.ERROR),
    C6_POSTED_NOT_BILLED(Severity.ERROR),
    C7_INVOICE_USAGE(Severity.ERROR),
    C8_INVOICE_JOURNAL(Severity.ERROR),
    C9_UNBILLED_BALANCE(Severity.ERROR),
    C10_FEES(Severity.ERROR),
    C11_FEE_REVENUE(Severity.ERROR);

    private final Severity severity;

    CheckCode(Severity severity) {
        this.severity = severity;
    }

    public Severity severity() {
        return severity;
    }
}
