package com.atharva.erp_telecom.reconciliation;

/**
 * The nine checks of the slice 3 design, in the order money flows, the two for fees of slice 7, the three for
 * payments of slice 8, the one for the ledger itself of slice 9 and the one for earned fees of slice 10.
 */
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
    C11_FEE_REVENUE(Severity.ERROR),
    C12_PAYMENT_JOURNAL(Severity.ERROR),
    C13_RECEIVABLES_BALANCE(Severity.ERROR),
    C14_PAYMENT_USE(Severity.ERROR),
    C15_LEDGER(Severity.ERROR),
    C16_EARNED_FEES(Severity.ERROR);

    private final Severity severity;

    CheckCode(Severity severity) {
        this.severity = severity;
    }

    public Severity severity() {
        return severity;
    }
}
