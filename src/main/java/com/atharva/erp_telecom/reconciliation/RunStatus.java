package com.atharva.erp_telecom.reconciliation;

public enum RunStatus {
    /** Started and not finished. A run left here belongs to a process that died. */
    RUNNING,
    /** Every check ran and none found an ERROR. Warnings are possible; see warningCount. */
    BALANCED,
    /** Every check ran and at least one ERROR was found. */
    DIFFERENCES,
    /** A check could not run, so nothing can be said about the books. */
    FAILED
}
