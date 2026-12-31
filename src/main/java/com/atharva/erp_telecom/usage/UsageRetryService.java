package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.mediation.MediationStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Posts usage that was rated and saved but never reached the ledger: the app stopped in between, or the
 * ledger refused it because no period was open. The row holds everything the journal needs, so nothing is
 * read from Kafka again and nothing is rated again.
 *
 * Safe to run twice, or beside the listener: the ledger key allows one journal per usage, and markPosted
 * only moves rows that are still RATED.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsageRetryService {

    /** Younger rows may still be on their way through the listener. Reconciliation check C4 waits as long. */
    public static final Duration STUCK_AFTER = Duration.ofMinutes(15);

    static final int PAGE_SIZE = 500;

    private final MediatedUsageRepository usage;
    private final UsagePipeline pipeline;

    public UsageRetryResult retryStuck() {
        // created_on is written by Hibernate in the JVM's zone, so it is compared in that zone too.
        LocalDateTime createdBefore = LocalDateTime.now().minus(STUCK_AFTER);
        int found = 0, posted = 0, alreadyPosted = 0, failed = 0;
        List<UsageRetryResult.Failure> failures = new ArrayList<>();

        long lastId = 0;
        List<MediatedUsageEntity> page;
        do {
            // By id, not by page number: posted rows leave the result, so numbered pages would skip rows.
            page = usage.findByStatusAndCreatedOnBeforeAndIdGreaterThanOrderById(
                    MediationStatus.RATED, createdBefore, lastId, Limit.of(PAGE_SIZE));
            for (MediatedUsageEntity row : page) {
                found++;
                lastId = row.getId();
                try {
                    if (pipeline.post(row) == UsageOutcome.POSTED) {
                        posted++;
                    } else {
                        alreadyPosted++;
                    }
                } catch (RuntimeException e) {
                    // One bad row must not hold up the rest.
                    failed++;
                    log.warn("Stuck usage {}:{} could not be posted: {}",
                            row.getSourceSystem(), row.getSourceEventId(), e.getMessage());
                    if (failures.size() < UsageRetryResult.MAX_FAILURES) {
                        failures.add(new UsageRetryResult.Failure(
                                row.getSourceSystem(), row.getSourceEventId(), e.getMessage()));
                    }
                }
            }
        } while (page.size() == PAGE_SIZE);

        log.info("Stuck usage retry: found={}, posted={}, alreadyPosted={}, failed={}", found, posted, alreadyPosted, failed);
        return new UsageRetryResult(found, posted, alreadyPosted, failed, failures);
    }
}
