package com.atharva.erp_telecom.usage;

public enum UsageOutcome {
    /** This delivery created the journal. */
    POSTED,
    /** The event had already been posted; nothing new was written. */
    DUPLICATE,
    /** Rated to 0.00, so there is nothing to post. */
    ZERO_RATED
}
