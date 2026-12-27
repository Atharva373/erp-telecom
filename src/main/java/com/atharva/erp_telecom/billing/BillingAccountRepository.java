package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Billing accounts are AR finance profiles (KDD-07). */
public interface BillingAccountRepository extends JpaRepository<FinanceProfile, Long> {

    @Query("""
        SELECT fp FROM FinanceProfile fp
        WHERE fp.profileType = com.atharva.erp_telecom.invoicing.enums.FinanceProfileType.AR
          AND fp.active = TRUE
          AND fp.billCycleDay IS NOT NULL
        ORDER BY fp.financeProfileId
    """)
    List<FinanceProfile> findActiveBillingAccounts();

    /** Billing accounts with a subscription that started by this day, also when it or the account has ended since. */
    @Query("""
        SELECT DISTINCT c.financeProfile.financeProfileId FROM Contract c
        WHERE c.contractStatus IN (com.atharva.erp_telecom.salesorder.enums.ContractStatus.ACTIVE,
                                   com.atharva.erp_telecom.salesorder.enums.ContractStatus.TERMINATED)
          AND c.contractStartDate <= :day AND c.financeProfile.billCycleDay IS NOT NULL
        ORDER BY c.financeProfile.financeProfileId
    """)
    List<Long> findIdsWithSubscriptions(LocalDate day);

    /**
     * Whoever changes what a billing account owes or has paid takes this lock first, and locks an invoice only after
     * it, so that nobody waits in a circle.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT fp FROM FinanceProfile fp WHERE fp.financeProfileId = :id")
    Optional<FinanceProfile> findByIdForUpdate(Long id);

    List<FinanceProfile> findByBusinessEntityBusinessEntityIdAndProfileTypeOrderByFinanceProfileId(
            Long businessEntityId, FinanceProfileType profileType);
}
