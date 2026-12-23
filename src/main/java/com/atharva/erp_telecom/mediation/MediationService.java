package com.atharva.erp_telecom.mediation;

import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.rating.RatedUsage;
import com.atharva.erp_telecom.rating.RatingService;
import com.atharva.erp_telecom.rating.UsageRateEntity;
import com.atharva.erp_telecom.rating.UsageRateRepository;
import com.atharva.erp_telecom.salesorder.enums.ContractStatus;
import com.atharva.erp_telecom.salesorder.persistence.repository.ContractRepository;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.usage.UsageEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

/**
 * Turns a raw usage event into a rated, deduplicated row tied to a subscription
 * (Contract) and billing account (FinanceProfile).
 */
@Service
@RequiredArgsConstructor
public class MediationService {

    private final MediatedUsageRepository repository;
    private final UsageConflictRepository conflicts;
    private final ContractRepository contractRepository;
    private final UsageRateRepository usageRates;
    private final RatingService ratingService;
    private final ZoneId ledgerZone;

    public Optional<MediatedUsageEntity> find(UsageEvent event) {
        return repository.findFirstBySourceSystemAndSourceEventIdOrderByVersionDesc(event.sourceSystem(), event.eventId());
    }

    /**
     * Resolves the subscriber, rates the usage and inserts the row, in one transaction.
     * A duplicate (source_system, source_event_id) makes saveAndFlush throw
     * DataIntegrityViolationException; the transaction rolls back and the caller handles it.
     */
    @Transactional
    public MediatedUsageEntity mediateAndRate(UsageEvent event) {
        return rateAndSave(event, 1, null);
    }

    /**
     * The next version of a usage record, with corrected content. It keeps the original rate as long as the
     * usage stays on the same contract, because a wrong quantity is no reason to reprice; reRate asks for
     * the price table's rate on the usage date (KDD-54).
     */
    @Transactional
    public MediatedUsageEntity saveNextVersion(MediatedUsageEntity previous, UsageEvent corrected, boolean reRate) {
        return rateAndSave(corrected, previous.getVersion() + 1, reRate ? null : previous);
    }

    /** keepRateOf: use this row's rate when the usage is on the same contract. NULL for the price table's rate on the usage date. */
    private MediatedUsageEntity rateAndSave(UsageEvent event, int version, MediatedUsageEntity keepRateOf) {
        LocalDate usageDate = LocalDate.ofInstant(event.occurredAt(), ledgerZone);

        Contract contract = contractRepository
                .findActiveBySubscriberOn(event.subscriberId(), ContractStatus.ACTIVE, usageDate)
                .orElseThrow(() -> new InvalidUsageEventException(
                        "No ACTIVE contract for subscriberId=" + event.subscriberId() + " on " + usageDate));

        FinanceProfile billingAccount = contract.getFinanceProfile();
        if (billingAccount == null || billingAccount.getProfileType() != FinanceProfileType.AR
                || !Boolean.TRUE.equals(billingAccount.getActive())) {
            throw new InvalidUsageEventException("Contract " + contract.getContractNumber()
                    + " has no active AR billing account");
        }
        // The billing account, not the event, decides which company books the revenue.
        if (!event.companyCode().equals(billingAccount.getCompanyCode())) {
            throw new InvalidUsageEventException("Event companyCode=" + event.companyCode()
                    + " but billing account belongs to " + billingAccount.getCompanyCode());
        }

        ChargePlan plan = contract.getChargePlan();
        if (plan == null) {
            throw new InvalidUsageEventException("Contract " + contract.getContractNumber() + " has no charge plan");
        }
        if (!plan.getCurrency().equals(billingAccount.getCurrencyCode())) {
            throw new InvalidUsageEventException("Charge plan currency " + plan.getCurrency()
                    + " differs from billing account currency " + billingAccount.getCurrencyCode());
        }

        BigDecimal rate;
        Long usageRateId;
        if (keepRateOf != null && keepRateOf.getContractId().equals(contract.getContractId())) {
            rate = keepRateOf.getRatePerUnit();
            usageRateId = keepRateOf.getUsageRateId();
        } else {
            // The price on the day of use, however late the event arrives or is replayed.
            UsageRateEntity price = usageRates.findPriceOn(plan.getChargePlanId(), event.usageType(), usageDate)
                    .orElseThrow(() -> new InvalidUsageEventException("No " + event.usageType()
                            + " price on charge plan " + plan.getChargePlanId() + " for " + usageDate));
            rate = price.getRatePerUnit();
            usageRateId = price.getId();
        }
        RatedUsage rated = ratingService.rate(event.usageType(), event.quantity(), event.unit(), rate);

        MediatedUsageEntity row = new MediatedUsageEntity();
        row.setSourceSystem(event.sourceSystem());
        row.setSourceEventId(event.eventId());
        row.setVersion(version);
        row.setPayloadHash(PayloadHash.of(event));
        row.setCompanyCode(billingAccount.getCompanyCode());
        row.setSubscriberId(event.subscriberId());
        row.setContractId(contract.getContractId());
        row.setFinanceProfileId(billingAccount.getFinanceProfileId());
        row.setUsageType(event.usageType());
        row.setQuantity(event.quantity());
        row.setUnit(event.unit());
        row.setRatedQuantity(rated.ratedQuantity());
        row.setOccurredAt(event.occurredAt());
        row.setRatePerUnit(rated.ratePerUnit());
        row.setUsageRateId(usageRateId);
        row.setAmount(rated.amount());
        row.setCurrencyCode(plan.getCurrency());
        row.setStatus(rated.amount().signum() == 0 ? MediationStatus.ZERO_RATED : MediationStatus.RATED);
        return repository.saveAndFlush(row);
    }

    /** RATED to POSTED only. A second worker finishing late finds the row POSTED or BILLED and changes nothing. */
    @Transactional
    public void markPosted(Long mediatedUsageId, Long journalEntryId, LocalDateTime postingDate) {
        repository.markPosted(mediatedUsageId, journalEntryId, postingDate);
    }

    /**
     * Counts the delivery and keeps its content, so a person can later see what differs (check C3).
     * Content that was charged before and corrected since is an old message, not a new question.
     */
    @Transactional
    public void recordConflict(Long mediatedUsageId, UsageEvent event) {
        if (repository.existsBySourceSystemAndSourceEventIdAndPayloadHash(
                event.sourceSystem(), event.eventId(), PayloadHash.of(event))) {
            return;
        }
        repository.incrementPayloadMismatch(mediatedUsageId);
        conflicts.saveIfNew(event.sourceSystem(), event.eventId(), PayloadHash.of(event), event.companyCode(),
                event.subscriberId(), event.usageType().name(), event.quantity(), event.unit().name(),
                event.occurredAt(), Instant.now());
    }
}
