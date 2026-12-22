package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.accounting.domain.event.UsageAccountingEvent;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.accounting.service.PostingResult;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.mediation.PayloadHash;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * One usage event -> at most one mediated row -> at most one journal.
 *
 * Deliberately NOT @Transactional. It runs two short transactions:
 *   1. MediationService.mediateAndRate() commits the row with status RATED.
 *   2. AccountingService.process() posts the journal in its own transaction (it must be
 *      called outside any transaction, see ADR 0001), then the row is marked POSTED.
 * If the process dies between the two, redelivery finds the RATED row and resumes at step 2.
 * The ledger's idempotency key guarantees that resuming can never post twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsagePipeline {

    private final MediationService mediationService;
    private final AccountingService accountingService;
    private final PostingDateRule postingDateRule;
    private final ZoneId ledgerZone;

    public UsageOutcome handle(UsageEvent event) {
        event.validate();

        MediatedUsageEntity row = mediationService.find(event).orElse(null);
        if (row == null) {
            try {
                row = mediationService.mediateAndRate(event);
            } catch (DataIntegrityViolationException e) {
                // Another delivery inserted the same (sourceSystem, eventId) between our find and
                // our insert. If that row exists now, continue with it; otherwise the violation was
                // about something else and must not be swallowed.
                row = mediationService.find(event).orElseThrow(() -> e);
                log.info("Concurrent delivery of usage event sourceTxId={}", event.sourceTransactionId());
                checkSamePayload(row, event);
            }
        } else {
            log.info("Redelivered usage event sourceTxId={}, status={}", event.sourceTransactionId(), row.getStatus());
            checkSamePayload(row, event);
        }

        return switch (row.getStatus()) {
            // BILLED is later than POSTED: a redelivery after the bill run is still just a duplicate.
            case POSTED, BILLED -> UsageOutcome.DUPLICATE;
            case ZERO_RATED -> UsageOutcome.ZERO_RATED;
            case RATED -> post(row);
        };
    }

    /**
     * Step 2 on its own: posts a RATED row and marks it POSTED. DUPLICATE means the journal existed already.
     * Also the entry point for retrying stuck usage. Call it outside a transaction, like handle().
     */
    UsageOutcome post(MediatedUsageEntity row) {
        PostingResult result = accountingService.process(toAccountingEvent(row));
        // The journal's own date, not the one just asked for: a resumed row may have been posted earlier.
        mediationService.markPosted(row.getId(), result.journal().getId(), result.journal().getPostingDate());
        return result.duplicate() ? UsageOutcome.DUPLICATE : UsageOutcome.POSTED;
    }

    /**
     * Same key but different content (e.g. a corrected quantity) is not a harmless duplicate.
     * We keep the first version, count the mismatch on the row and log it; reconciliation
     * (slice 4) reports rows with a non-zero count.
     */
    private void checkSamePayload(MediatedUsageEntity row, UsageEvent event) {
        if (!row.getPayloadHash().equals(PayloadHash.of(event))) {
            log.warn("Usage event redelivered with DIFFERENT payload sourceTxId={}, keeping first version",
                    event.sourceTransactionId());
            mediationService.recordPayloadMismatch(row.getId());
        }
    }

    private UsageAccountingEvent toAccountingEvent(MediatedUsageEntity row) {
        return UsageAccountingEvent.builder()
                .sourceTransactionId(row.getSourceSystem() + ":" + row.getSourceEventId())
                .sourceSystem(row.getSourceSystem())
                .companyCode(row.getCompanyCode())
                .currencyCode(row.getCurrencyCode())
                .financeProfileId(String.valueOf(row.getFinanceProfileId()))
                .subscriberId(row.getSubscriberId())
                .amount(row.getAmount())
                .postingDate(postingDateRule.dateFor(row.getCompanyCode(),
                        LocalDateTime.ofInstant(row.getOccurredAt(), ledgerZone)))
                .build();
    }
}
