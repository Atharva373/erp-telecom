package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationStatus;
import com.atharva.erp_telecom.mediation.PayloadHash;
import com.atharva.erp_telecom.mediation.UsagePriceService;
import com.atharva.erp_telecom.rating.RatingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Corrects many charges after a price was entered late (KDD-72): every charge of one plan and usage type, used
 * on or after a day, whose price differs from the price table. Each one is an ordinary correction with its own
 * reversal and reason, in its own transaction, so one failure does not undo the others.
 *
 * Invoiced charges are only listed. Correcting one issues a credit note, which a person decides per charge.
 * Safe to run again: a corrected charge has the right price and is no longer found.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsageReRateService {

    private final UsagePriceService prices;
    private final RatingService rating;
    private final UsageCorrectionService corrections;

    public ReRatePreview preview(Long chargePlanId, UsageType usageType, LocalDate from) {
        Totals totals = new Totals();
        prices.forEachOtherPrice(chargePlanId, usageType, from, totals::add);
        return totals.preview();
    }

    /**
     * @param expectedCharges the number of charges in the preview the person looked at. If it is different now,
     *                        nothing is corrected
     */
    public ReRateResult run(Long chargePlanId, UsageType usageType, LocalDate from, int expectedCharges,
                            String reason, String by) {
        int now = preview(chargePlanId, usageType, from).charges();
        if (now != expectedCharges) {
            throw new RepairRefusedException("The preview is out of date: " + now + " charge(s) to correct now, not "
                    + expectedCharges);
        }
        Run run = new Run(reason, by);
        prices.forEachOtherPrice(chargePlanId, usageType, from, run::correct);
        log.info("Re-rate of {} on charge plan {} from {} by {}: corrected={}, difference={}, notPosted={}, failed={}",
                usageType, chargePlanId, from, by, run.corrected, run.difference, run.notPosted, run.failed);
        return new ReRateResult(run.corrected, run.difference, run.notPosted, run.failed, run.failures);
    }

    private static boolean canBeCorrected(MediatedUsageEntity row) {
        return row.getStatus() == MediationStatus.POSTED || row.getStatus() == MediationStatus.ZERO_RATED;
    }

    private class Totals {
        private int charges, notPosted, invoicedTotal;
        private BigDecimal oldAmount = BigDecimal.ZERO.setScale(RatingService.MONEY_SCALE);
        private BigDecimal newAmount = oldAmount;
        private final List<ReRatePreview.Invoiced> invoiced = new ArrayList<>();

        void add(MediatedUsageEntity row, BigDecimal price) {
            BigDecimal amount = rating.rate(row.getUsageType(), row.getQuantity(), row.getUnit(), price).amount();
            if (canBeCorrected(row)) {
                charges++;
                oldAmount = oldAmount.add(row.getAmount());
                newAmount = newAmount.add(amount);
            } else if (row.getStatus() == MediationStatus.BILLED) {
                invoicedTotal++;
                if (invoiced.size() < ReRatePreview.MAX_INVOICED) {
                    invoiced.add(new ReRatePreview.Invoiced(row.getSourceSystem(), row.getSourceEventId(),
                            row.getVersion(), row.getAmount(), amount));
                }
            } else {
                notPosted++;
            }
        }

        ReRatePreview preview() {
            return new ReRatePreview(charges, oldAmount, newAmount, newAmount.subtract(oldAmount), notPosted,
                    invoicedTotal, invoiced);
        }
    }

    @RequiredArgsConstructor
    private class Run {
        private final String reason;
        private final String by;
        private int corrected, notPosted, failed;
        private BigDecimal difference = BigDecimal.ZERO.setScale(RatingService.MONEY_SCALE);
        private final List<ReRateResult.Failure> failures = new ArrayList<>();

        void correct(MediatedUsageEntity row, BigDecimal price) {
            if (!canBeCorrected(row)) {
                return;
            }
            try {
                CorrectionResult result = corrections.reRate(contentOf(row), row.getVersion(), reason, by);
                corrected++;
                difference = difference.add(result.newAmount()).subtract(result.oldAmount());
                if (result.status() == MediationStatus.RATED) {
                    notPosted++;
                }
            } catch (RuntimeException e) {
                // One bad charge must not hold up the rest.
                failed++;
                log.warn("Usage {}:{} could not be re-rated: {}", row.getSourceSystem(), row.getSourceEventId(), e.getMessage());
                if (failures.size() < ReRateResult.MAX_FAILURES) {
                    failures.add(new ReRateResult.Failure(row.getSourceSystem(), row.getSourceEventId(), e.getMessage()));
                }
            }
        }
    }

    /** The event the charge was made from. The hash proves that the row kept every digit of it. */
    private static UsageEvent contentOf(MediatedUsageEntity row) {
        UsageEvent event = new UsageEvent(UsageEvent.SUPPORTED_SCHEMA_VERSION, row.getSourceEventId(),
                row.getSourceSystem(), row.getCompanyCode(), row.getSubscriberId(), row.getUsageType(),
                row.getQuantity(), row.getUnit(), row.getOccurredAt());
        if (!PayloadHash.of(event).equals(row.getPayloadHash())) {
            throw new RepairRefusedException("The event had more decimals than were stored; correct it with its original content");
        }
        return event;
    }
}
