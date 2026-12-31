package com.atharva.erp_telecom.rating;

import com.atharva.erp_telecom.usage.UsageType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface UsageRateRepository extends JpaRepository<UsageRateEntity, Long> {

    /** The price on that day: the latest start date wins, and the newest entry if two share it. */
    default Optional<UsageRateEntity> findPriceOn(Long chargePlanId, UsageType usageType, LocalDate day) {
        return findFirstByChargePlanIdAndUsageTypeAndEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(
                chargePlanId, usageType, day);
    }

    Optional<UsageRateEntity> findFirstByChargePlanIdAndUsageTypeAndEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(
            Long chargePlanId, UsageType usageType, LocalDate day);

    /** The next price change after that day. */
    Optional<UsageRateEntity> findFirstByChargePlanIdAndUsageTypeAndEffectiveFromGreaterThanOrderByEffectiveFrom(
            Long chargePlanId, UsageType usageType, LocalDate day);

    List<UsageRateEntity> findByChargePlanIdOrderByUsageTypeAscEffectiveFromDescIdDesc(Long chargePlanId);
}
