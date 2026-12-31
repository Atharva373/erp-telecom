package com.atharva.erp_telecom.usage;

/**
 * Kind of network usage. Each type is rated in one canonical unit, so a tariff
 * rate always means "price per canonical unit" no matter which unit the switch sent.
 */
public enum UsageType {
    VOICE("SECONDS"),
    DATA("MB"),
    SMS("COUNT");

    private final String canonicalUnit;

    UsageType(String canonicalUnit) {
        this.canonicalUnit = canonicalUnit;
    }

    public UsageUnit canonicalUnit() {
        return UsageUnit.valueOf(canonicalUnit);
    }
}
