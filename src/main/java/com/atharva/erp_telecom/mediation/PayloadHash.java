package com.atharva.erp_telecom.mediation;

import com.atharva.erp_telecom.usage.UsageEvent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Fingerprint of the fields that change what we charge. Quantity is normalised
 * ("125" and "125.000" hash the same) so formatting differences are not reported as conflicts.
 */
public final class PayloadHash {

    private PayloadHash() {}

    public static String of(UsageEvent e) {
        String canonical = String.join("|",
                e.companyCode(),
                e.subscriberId(),
                e.usageType().name(),
                e.quantity().stripTrailingZeros().toPlainString(),
                e.unit().name(),
                e.occurredAt().toString());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }
}
