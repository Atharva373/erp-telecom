package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.accounting.domain.event.UsageAccountingEvent;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.accounting.service.PostingResult;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.mediation.MediationStatus;
import com.atharva.erp_telecom.mediation.PayloadHash;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * One usage event -> at most one mediated row -> at most one journal. A correction adds the next row (KDD-53).
 *
 * A new record takes the short way: the row, its journal and the mark POSTED are saved in one transaction, so there
 * is one commit and nothing half done (KDD-168).
 *
 * When that fails for any reason, nothing of it is left and the record goes step by step:
 *   1. MediationService.mediateAndRate() commits the row with status RATED.
 *   2. AccountingService.process() posts the journal in its own transaction (it must be
 *      called outside any transaction, see ADR 0001), then the row is marked POSTED.
 * So a record that cannot be posted now is still saved with its price, and redelivery finds the RATED row and resumes
 * at step 2. The ledger's idempotency key guarantees that resuming can never post twice.
 *
 * The class itself is deliberately NOT @Transactional, because of step 2.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsagePipeline {

    private final MediationService mediationService;
    private final AccountingService accountingService;
    private final PostingDateRule postingDateRule;
    private final ZoneId ledgerZone;
    private final TransactionTemplate transaction;

    public UsageOutcome handle(UsageEvent event) {
        event.validate();

        MediatedUsageEntity row = mediationService.find(event).orElse(null);
        if (row == null) {
            try {
                return transaction.execute(status -> saveAndPost(event));
            } catch (InvalidUsageEventException e) {
                throw e;
            } catch (RuntimeException e) {
                // Mostly a copy that another worker saved first, or a closed month. Each step alone decides what to do.
                log.info("Usage event sourceTxId={} goes step by step: {}", event.sourceTransactionId(), e.toString());
                row = mediationService.find(event).orElse(null);
            }
        }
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
            // REVERSED here means cancelled, and the source sending it again must not charge it again.
            case POSTED, BILLED, REVERSED -> UsageOutcome.DUPLICATE;
            case ZERO_RATED -> UsageOutcome.ZERO_RATED;
            case RATED -> post(row);
        };
    }

    private UsageOutcome saveAndPost(UsageEvent event) {
        MediatedUsageEntity row = mediationService.mediateAndRate(event);
        if (row.getStatus() == MediationStatus.ZERO_RATED) {
            return UsageOutcome.ZERO_RATED;
        }
        JournalEntryEntity journal = accountingService.postInTransaction(toAccountingEvent(row));
        mediationService.markPosted(row.getId(), journal.getId(), journal.getPostingDate());
        return UsageOutcome.POSTED;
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
     * We keep the version that is charged and save the other one; reconciliation reports it until a person decides.
     */
    private void checkSamePayload(MediatedUsageEntity row, UsageEvent event) {
        if (!row.getPayloadHash().equals(PayloadHash.of(event))) {
            log.warn("Usage event redelivered with DIFFERENT payload sourceTxId={}, keeping the charged version",
                    event.sourceTransactionId());
            mediationService.recordConflict(row.getId(), event);
        }
    }

    private UsageAccountingEvent toAccountingEvent(MediatedUsageEntity row) {
        boolean firstVersion = row.getVersion() == 1;
        return UsageAccountingEvent.builder()
                .sourceTransactionId(row.getSourceSystem() + ":" + row.getSourceEventId())
                .sourceSystem(row.getSourceSystem())
                .companyCode(row.getCompanyCode())
                .currencyCode(row.getCurrencyCode())
                .financeProfileId(String.valueOf(row.getFinanceProfileId()))
                .subscriberId(row.getSubscriberId())
                .amount(row.getAmount())
                // A corrected version is dated today, like the reversal of the version it replaces, and has its
                // own key: under the first version's key the ledger would find the reversed journal.
                .postingDate(firstVersion
                        ? postingDateRule.dateFor(row.getCompanyCode(), LocalDateTime.ofInstant(row.getOccurredAt(), ledgerZone))
                        : postingDateRule.today())
                .idempotencyKey(firstVersion ? null : "REVISION:" + row.getId())
                .build();
    }
}
