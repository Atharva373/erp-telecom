package com.atharva.erp_telecom.salesorder.persistence.repository;

import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import com.atharva.erp_telecom.salesorder.enums.ContractStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface ContractRepository extends JpaRepository<Contract,Long> {
    List<Contract> findByBusinessEntity(BusinessEntity businessEntity);
    List<Contract> findByContractStatus(ContractStatus contractStatus);
    /** The subscription a usage event belongs to, with billing account and charge plan loaded. */
    @Query("""
        SELECT c FROM Contract c
        LEFT JOIN FETCH c.financeProfile
        LEFT JOIN FETCH c.chargePlan
        WHERE c.subscriberId = :subscriberId
          AND c.contractStatus = :status
          AND c.contractStartDate <= :usageDate
          AND (c.contractEndDate IS NULL OR c.contractEndDate >= :usageDate)
    """)
    Optional<Contract> findActiveBySubscriberOn(@Param("subscriberId") String subscriberId,
                                                @Param("status") ContractStatus status,
                                                @Param("usageDate") LocalDate usageDate);
}
