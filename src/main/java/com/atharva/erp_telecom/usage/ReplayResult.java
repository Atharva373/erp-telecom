package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.MediationStatus;

import java.util.List;

/**
 * What replaying one rejected event did.
 *
 * @param open        true when the event still is not usage, so check C1 keeps reporting it
 * @param usageStatus status of the usage, or null while the event is open
 * @param messages    the messages tried, oldest first
 */
public record ReplayResult(String sourceSystem, String eventId, boolean open, MediationStatus usageStatus,
                           List<Message> messages) {

    /** @param result a {@link UsageOutcome} when accepted, else the reason */
    public record Message(Long id, boolean accepted, String result) {
    }
}
