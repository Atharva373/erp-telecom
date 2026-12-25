package com.atharva.erp_telecom.billing;

/** The two fees a plan can have besides usage. */
public enum FeeType {
    /** Charged once, on the first invoice after the start of the subscription. */
    ONE_OFF,
    /** Charged for every day of service, at the end of each bill cycle. */
    MONTHLY
}
