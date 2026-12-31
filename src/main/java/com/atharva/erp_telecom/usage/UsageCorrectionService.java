package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.billing.CreditNoteService;
import com.atharva.erp_telecom.accounting.service.JournalEntryService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.accounting.service.PostingPeriodService;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.mediation.MediationStatus;
import com.atharva.erp_telecom.mediation.PayloadHash;
import com.atharva.erp_telecom.mediation.UsageConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Corrects or cancels a wrong charge. Nothing is edited: the old version is reversed and kept, and the right
 * content becomes the next version (KDD-53). If the charge is on an invoice, a credit note takes it off first
 * and the next bill run invoices the right one (KDD-50).
 *
 * Deliberately NOT @Transactional. It runs in two steps, like the pipeline:
 *   1. One transaction issues the credit note if needed, reverses the journal, marks the old version REVERSED, saves the new version as RATED
 *      and records who asked and why. Either all of it happens or nothing.
 *   2. The new version is posted like any usage, outside a transaction. If that fails, the row is still
 *      RATED: check C4 reports it and the stuck usage retry posts it.
 */
@Slf4j
@Service
public class UsageCorrectionService {

    private final MediatedUsageRepository usage;
    private final MediationService mediationService;
    private final UsageConflictRepository conflicts;
    private final UsageCorrectionRepository corrections;
    private final JournalEntryService journals;
    private final PostingPeriodService periods;
    private final PostingDateRule postingDateRule;
    private final CreditNoteService creditNotes;
    private final UsagePipeline pipeline;
    private final TransactionTemplate tx;

    public UsageCorrectionService(MediatedUsageRepository usage, MediationService mediationService,
                                  UsageConflictRepository conflicts, UsageCorrectionRepository corrections,
                                  JournalEntryService journals, PostingPeriodService periods,
                                  PostingDateRule postingDateRule, CreditNoteService creditNotes, UsagePipeline pipeline,
                                  PlatformTransactionManager transactionManager) {
        this.usage = usage;
        this.mediationService = mediationService;
        this.conflicts = conflicts;
        this.corrections = corrections;
        this.journals = journals;
        this.periods = periods;
        this.postingDateRule = postingDateRule;
        this.creditNotes = creditNotes;
        this.pipeline = pipeline;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** creditNoteNumber is NULL when the version was not on an invoice. */
    private record Reversed(MediatedUsageEntity version, String creditNoteNumber) {
    }

    private record Corrected(Reversed old, MediatedUsageEntity next) {
    }

    /** The versions of a usage record, oldest first, and the corrections between them. */
    public record History(List<MediatedUsageEntity> versions, List<UsageCorrectionEntity> corrections) {
    }

    /**
     * Charges the usage again with this content, at the price of its usage date. Sending the same content is
     * how a charge gets a price that was entered late; it is refused when that would change nothing.
     *
     * @param version the version the person looked at. If it was corrected meanwhile the request is refused,
     *                so a double click or an outdated screen changes nothing
     */
    public CorrectionResult correct(UsageEvent corrected, int version, String reason, String by) {
        return correct(corrected, version, reason, by, true);
    }

    /**
     * Charges the same content again at the price in the table, unless the charge is on an invoice. That is
     * checked under the lock, so a bill run that gets there first never leads to a credit note nobody asked for.
     */
    CorrectionResult reRate(UsageEvent content, int version, String reason, String by) {
        return correct(content, version, reason, by, false);
    }

    private CorrectionResult correct(UsageEvent corrected, int version, String reason, String by, boolean invoicedToo) {
        corrected.validate();
        Corrected result = tx.execute(t -> {
            Reversed reversed = reverse(corrected.sourceSystem(), corrected.eventId(), version, by, invoicedToo);
            MediatedUsageEntity old = reversed.version();
            String newContent = PayloadHash.of(corrected);
            MediatedUsageEntity next = mediationService.saveNextVersion(old, corrected);
            if (newContent.equals(old.getPayloadHash()) && next.getRatePerUnit().compareTo(old.getRatePerUnit()) == 0) {
                throw new RepairRefusedException("Version " + version + " already has this content and price");
            }
            conflicts.accept(corrected.sourceSystem(), corrected.eventId(), newContent, by, reason, Instant.now());
            record(old, next, reason, by);
            return new Corrected(reversed, next);
        });

        MediatedUsageEntity old = result.old().version();
        MediatedUsageEntity next = result.next();
        MediationStatus status = next.getStatus();
        String problem = null;
        if (status == MediationStatus.RATED) {
            try {
                pipeline.post(next);
                status = MediationStatus.POSTED;
            } catch (RuntimeException e) {
                // The correction itself is committed, so this is not a failed request.
                problem = e.getMessage();
                log.warn("Corrected usage {} version {} is not posted yet", corrected.sourceTransactionId(),
                        next.getVersion(), e);
            }
        }
        log.info("Usage {} corrected by {} from version {} ({}) to {} ({}): {}", corrected.sourceTransactionId(), by,
                version, old.getAmount(), next.getVersion(), next.getAmount(), reason);
        return new CorrectionResult(corrected.sourceSystem(), corrected.eventId(), next.getVersion(), status,
                old.getAmount(), next.getAmount(), result.old().creditNoteNumber(), problem);
    }

    /** Takes the charge back without a new one, for usage that never happened. The source resending it stays a duplicate. */
    public CorrectionResult cancel(String sourceSystem, String eventId, int version, String reason, String by) {
        Reversed reversed = tx.execute(t -> {
            Reversed r = reverse(sourceSystem, eventId, version, by, true);
            record(r.version(), null, reason, by);
            return r;
        });
        MediatedUsageEntity old = reversed.version();
        log.info("Usage {}:{} version {} ({}) cancelled by {}: {}", sourceSystem, eventId, version, old.getAmount(), by, reason);
        return new CorrectionResult(sourceSystem, eventId, version, old.getStatus(), old.getAmount(),
                BigDecimal.ZERO.setScale(old.getAmount().scale()), reversed.creditNoteNumber(), null);
    }

    public History history(String sourceSystem, String eventId) {
        List<MediatedUsageEntity> versions =
                usage.findBySourceSystemAndSourceEventIdOrderByVersion(sourceSystem, eventId);
        if (versions.isEmpty()) {
            throw new ResourceNotFoundException("No usage " + sourceSystem + ":" + eventId);
        }
        return new History(versions,
                corrections.findByOldUsageIdIn(versions.stream().map(MediatedUsageEntity::getId).toList()));
    }

    /**
     * Locks the version, checks that it may be taken back, and reverses it. The lock makes a second correction
     * wait and then find the version REVERSED, and the bill run find it no longer POSTED (or this find it BILLED
     * and issue a credit note).
     */
    private Reversed reverse(String sourceSystem, String eventId, int version, String by, boolean invoicedToo) {
        MediatedUsageEntity row = usage.findVersionForUpdate(sourceSystem, eventId, version)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No version " + version + " of usage " + sourceSystem + ":" + eventId));
        String refusal = switch (row.getStatus()) {
            case POSTED, ZERO_RATED -> null;
            case BILLED -> !invoicedToo ? "is on an invoice by now"
                    : row.getBilledInvoiceId() == null ? "is marked billed without an invoice" : null;
            case RATED -> "is not in the ledger yet; retry stuck usage first";
            case REVERSED -> "was already corrected or cancelled";
        };
        if (refusal != null) {
            throw new RepairRefusedException("Version " + version + " of usage " + sourceSystem + ":" + eventId
                    + " " + refusal);
        }

        LocalDateTime reversedOn = postingDateRule.today();
        String creditNoteNumber = null;
        try {
            // Checked for free usage too: its new version may cost something, and is posted today.
            periods.getRequiredOpenPeriod(row.getCompanyCode(), reversedOn.toLocalDate());
            if (row.getStatus() == MediationStatus.BILLED) {
                creditNoteNumber = creditNotes.issue(row).getCreditNoteNumber();
            }
            if (row.getStatus() != MediationStatus.ZERO_RATED) {
                reversedOn = journals.reverse(row.getJournalEntryId(), by).getPostingDate();
            }
        } catch (IllegalPostingRuleException e) {
            throw new RepairRefusedException("Nothing can be posted today: " + e.getMessage());
        }
        row.setStatus(MediationStatus.REVERSED);
        row.setReversedOn(reversedOn);
        return new Reversed(row, creditNoteNumber);
    }

    private void record(MediatedUsageEntity old, MediatedUsageEntity next, String reason, String by) {
        UsageCorrectionEntity correction = new UsageCorrectionEntity();
        correction.setOldUsageId(old.getId());
        correction.setNewUsageId(next == null ? null : next.getId());
        correction.setReason(reason);
        correction.setCorrectedBy(by);
        correction.setCorrectedOn(Instant.now());
        corrections.save(correction);
    }
}
