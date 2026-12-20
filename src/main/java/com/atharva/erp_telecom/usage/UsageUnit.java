package com.atharva.erp_telecom.usage;

import java.math.BigDecimal;

/**
 * Units a source system may send, with the exact factor that converts them to the
 * canonical unit of their usage type. Factors are exact decimals (1/1024 = 0.0009765625),
 * so conversion never loses precision.
 */
public enum UsageUnit {
    SECONDS(UsageType.VOICE, "1"),
    MINUTES(UsageType.VOICE, "60"),
    KB(UsageType.DATA, "0.0009765625"),
    MB(UsageType.DATA, "1"),
    GB(UsageType.DATA, "1024"),
    COUNT(UsageType.SMS, "1");

    private final UsageType usageType;
    private final BigDecimal toCanonicalFactor;

    UsageUnit(UsageType usageType, String toCanonicalFactor) {
        this.usageType = usageType;
        this.toCanonicalFactor = new BigDecimal(toCanonicalFactor);
    }

    public UsageType usageType() {
        return usageType;
    }

    public BigDecimal toCanonical(BigDecimal quantity) {
        return quantity.multiply(toCanonicalFactor);
    }
}
