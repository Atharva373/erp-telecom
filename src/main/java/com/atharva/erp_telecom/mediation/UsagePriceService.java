package com.atharva.erp_telecom.mediation;

import com.atharva.erp_telecom.exception.custom_exceptions.ChargePlanNotFoundException;
import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.rating.UsageRateEntity;
import com.atharva.erp_telecom.rating.UsageRateRepository;
import com.atharva.erp_telecom.usage.UsageType;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/** Lists and adds usage prices. A price is never changed or deleted: a newer entry replaces it (KDD-74). */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsagePriceService {

    static final int PAGE_SIZE = 500;
    private static final Instant NO_END = Instant.parse("9999-12-31T00:00:00Z");

    private final UsageRateRepository prices;
    private final MediatedUsageRepository usage;
    private final EntityManager entityManager;
    private final ZoneId ledgerZone;

    /**
     * @param lastDay  last day of the price, or null if no later price starts
     * @param replaced true when a newer entry has the same start date, so this one is not used at all
     */
    public record PriceEntry(UsageRateEntity price, LocalDate lastDay, boolean replaced) {
    }

    /** @param affected charges made before this entry that now have a different price in the table */
    public record AddedPrice(PriceEntry entry, AffectedCharges affected) {
    }

    /** Every entry of the plan: by usage type, then the latest start date first. */
    @Transactional(readOnly = true)
    public List<PriceEntry> list(Long chargePlanId) {
        requirePlan(chargePlanId);
        List<PriceEntry> entries = new ArrayList<>();
        UsageRateEntity newer = null;
        LocalDate lastDay = null;
        for (UsageRateEntity price : prices.findByChargePlanIdOrderByUsageTypeAscEffectiveFromDescIdDesc(chargePlanId)) {
            boolean sameType = newer != null && newer.getUsageType() == price.getUsageType();
            boolean replaced = sameType && newer.getEffectiveFrom().equals(price.getEffectiveFrom());
            if (!sameType) {
                lastDay = null;
            } else if (!replaced) {
                lastDay = newer.getEffectiveFrom().minusDays(1);
            }
            entries.add(new PriceEntry(price, replaced ? null : lastDay, replaced));
            newer = price;
        }
        return entries;
    }

    /**
     * Adds a price. A start date in the past is allowed, but it changes no charge: the result counts the
     * charges that no longer match, and check C2 reports each one until it is corrected (KDD-72).
     */
    @Transactional
    public AddedPrice add(Long chargePlanId, UsageType usageType, BigDecimal ratePerUnit, LocalDate effectiveFrom,
                          String reason, String by) {
        requirePlan(chargePlanId);
        Optional<UsageRateEntity> current = prices.findPriceOn(chargePlanId, usageType, effectiveFrom)
                .filter(p -> p.getEffectiveFrom().equals(effectiveFrom));
        if (current.isPresent() && current.get().getRatePerUnit().compareTo(ratePerUnit) == 0) {
            throw new RepairRefusedException("The " + usageType + " price on charge plan " + chargePlanId + " from "
                    + effectiveFrom + " is already " + ratePerUnit.toPlainString());
        }

        UsageRateEntity price = new UsageRateEntity();
        price.setChargePlanId(chargePlanId);
        price.setUsageType(usageType);
        price.setRatePerUnit(ratePerUnit);
        price.setEffectiveFrom(effectiveFrom);
        price.setReason(reason);
        price.setCreatedBy(by);
        price.setCreatedOn(Instant.now());
        prices.saveAndFlush(price);

        LocalDate nextStart = prices
                .findFirstByChargePlanIdAndUsageTypeAndEffectiveFromGreaterThanOrderByEffectiveFrom(
                        chargePlanId, usageType, effectiveFrom)
                .map(UsageRateEntity::getEffectiveFrom).orElse(null);
        AffectedCharges affected = usage.countOtherPrice(chargePlanId, usageType, ratePerUnit,
                effectiveFrom.atStartOfDay(ledgerZone).toInstant(),
                nextStart == null ? NO_END : nextStart.atStartOfDay(ledgerZone).toInstant());
        log.info("{} price {} from {} added to charge plan {} by {}; {} charge(s) have another price",
                usageType, ratePerUnit, effectiveFrom, chargePlanId, by, affected.total());
        return new AddedPrice(new PriceEntry(price, nextStart == null ? null : nextStart.minusDays(1), false), affected);
    }

    /**
     * Visits every charge of a plan and usage type, used on or after a day, whose price differs from the price
     * table, with the price it should have. Not one transaction: the visitor may correct the charge.
     */
    public void forEachOtherPrice(Long chargePlanId, UsageType usageType, LocalDate from,
                                  BiConsumer<MediatedUsageEntity, BigDecimal> visitor) {
        for (PriceEntry entry : list(chargePlanId)) {
            UsageRateEntity price = entry.price();
            if (price.getUsageType() != usageType || entry.replaced()
                    || (entry.lastDay() != null && entry.lastDay().isBefore(from))) {
                continue;
            }
            LocalDate firstDay = price.getEffectiveFrom().isAfter(from) ? price.getEffectiveFrom() : from;
            Instant usedFrom = firstDay.atStartOfDay(ledgerZone).toInstant();
            Instant usedBefore = entry.lastDay() == null ? NO_END
                    : entry.lastDay().plusDays(1).atStartOfDay(ledgerZone).toInstant();
            long lastId = 0;
            List<MediatedUsageEntity> page;
            do {
                // By id, not by page number: corrected charges leave the result, so numbered pages would skip some.
                page = usage.findOtherPrice(chargePlanId, usageType, price.getRatePerUnit(), usedFrom, usedBefore,
                        lastId, Limit.of(PAGE_SIZE));
                for (MediatedUsageEntity charge : page) {
                    lastId = charge.getId();
                    visitor.accept(charge, price.getRatePerUnit());
                }
            } while (page.size() == PAGE_SIZE);
        }
    }

    private void requirePlan(Long chargePlanId) {
        if (entityManager.find(ChargePlan.class, chargePlanId) == null) {
            throw new ChargePlanNotFoundException("No charge plan " + chargePlanId);
        }
    }
}
