package com.atharva.erp_telecom.mediation;

/** An undecided version beside the one that was charged. */
public record OpenConflict(UsageConflictEntity received, MediatedUsageEntity charged) {
}
