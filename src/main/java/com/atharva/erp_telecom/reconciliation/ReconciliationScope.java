package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.usage.UsageRetryService;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * The cut-offs every check of one run shares.
 *
 * @param asOf         last day covered
 * @param usedBefore   start of the next day in the ledger time zone, for instants such as occurredAt
 * @param postedBefore the same moment as a local date-time, for journal posting dates
 * @param stuckBefore  rows still in a passing status (RATED, ISSUED) and created before this are stuck;
 *                     younger ones may just be in progress (KDD-41)
 */
public record ReconciliationScope(LocalDate asOf, Instant usedBefore, LocalDateTime postedBefore,
                                  LocalDateTime stuckBefore) {

    static final Duration GRACE = UsageRetryService.STUCK_AFTER;

    public static ReconciliationScope of(LocalDate asOf, Instant now, ZoneId ledgerZone) {
        LocalDateTime nextDay = asOf.plusDays(1).atStartOfDay();
        return new ReconciliationScope(asOf, nextDay.atZone(ledgerZone).toInstant(), nextDay,
                // created_on columns are written as LocalDateTime.now(), so in the JVM's zone.
                LocalDateTime.ofInstant(now.minus(GRACE), ZoneId.systemDefault()));
    }
}
