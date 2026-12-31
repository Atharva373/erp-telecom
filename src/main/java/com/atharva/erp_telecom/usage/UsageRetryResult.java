package com.atharva.erp_telecom.usage;

import java.util.List;

/**
 * What one retry of stuck usage did.
 *
 * @param found         rows that were RATED for longer than the waiting time
 * @param posted        rows whose journal this run created
 * @param alreadyPosted rows whose journal existed already; only the status was missing
 * @param failed        rows still RATED; check C4 keeps reporting them
 * @param failures      the reason for the first failures, at most {@link #MAX_FAILURES}
 */
public record UsageRetryResult(int found, int posted, int alreadyPosted, int failed, List<Failure> failures) {

    static final int MAX_FAILURES = 20;

    public record Failure(String sourceSystem, String eventId, String reason) {
    }
}
