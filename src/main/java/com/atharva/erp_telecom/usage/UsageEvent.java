package com.atharva.erp_telecom.usage;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Contract of topic usage.events.v1 (schemaVersion 1). Produced by a network switch or
 * mediation device; one message per call, data session or SMS.
 *
 * eventId is assigned by the source and is unique only within one sourceSystem, so
 * (sourceSystem, eventId) together identify a usage record. The event carries no price:
 * pricing belongs to rating.
 */
public record UsageEvent(
        Integer schemaVersion,
        String eventId,
        String sourceSystem,
        String companyCode,
        String subscriberId,
        UsageType usageType,
        BigDecimal quantity,
        UsageUnit unit,
        Instant occurredAt
) {
    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    private static final int MAX_ID_LENGTH = 64;

    /** Throws InvalidUsageEventException (never retried) when the event is malformed. */
    public void validate() {
        if (schemaVersion == null || schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidUsageEventException("Unsupported schemaVersion=" + schemaVersion);
        }
        requireId("eventId", eventId);
        requireId("sourceSystem", sourceSystem);
        requireId("companyCode", companyCode);
        requireId("subscriberId", subscriberId);
        if (sourceSystem.contains(":")) {
            // ':' separates the parts of the ledger idempotency key
            throw new InvalidUsageEventException("sourceSystem must not contain ':'");
        }
        if (usageType == null || unit == null || quantity == null || occurredAt == null) {
            throw new InvalidUsageEventException("usageType, unit, quantity and occurredAt are required");
        }
        if (quantity.signum() <= 0) {
            throw new InvalidUsageEventException("quantity must be positive, was " + quantity);
        }
        if (unit.usageType() != usageType) {
            throw new InvalidUsageEventException("unit " + unit + " does not fit usageType " + usageType);
        }
    }

    /** Source reference stored on the journal; becomes part of the ledger idempotency key. */
    public String sourceTransactionId() {
        return sourceSystem + ":" + eventId;
    }

    private static void requireId(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new InvalidUsageEventException(field + " is required");
        }
        if (value.length() > MAX_ID_LENGTH) {
            throw new InvalidUsageEventException(field + " longer than " + MAX_ID_LENGTH + " characters");
        }
    }
}
