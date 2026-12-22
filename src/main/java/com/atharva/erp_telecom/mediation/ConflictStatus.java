package com.atharva.erp_telecom.mediation;

public enum ConflictStatus {
    /** Nobody has decided yet; check C3 reports it. */
    OPEN,
    /** The charge was corrected to this version. Set by a correction, not by hand. */
    ACCEPTED,
    /** The version already charged is the right one. */
    DISMISSED
}
