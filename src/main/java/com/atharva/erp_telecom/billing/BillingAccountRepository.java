package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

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

    List<FinanceProfile> findByBusinessEntityBusinessEntityIdAndProfileTypeOrderByFinanceProfileId(
            Long businessEntityId, FinanceProfileType profileType);
}
