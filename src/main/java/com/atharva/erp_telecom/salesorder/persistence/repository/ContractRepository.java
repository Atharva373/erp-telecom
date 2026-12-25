package com.atharva.erp_telecom.salesorder.persistence.repository;

import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import com.atharva.erp_telecom.salesorder.enums.ContractStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ContractRepository extends JpaRepository<Contract,Long> {
    List<Contract> findByBusinessEntity(BusinessEntity businessEntity);
    List<Contract> findByContractStatus(ContractStatus contractStatus);
    List<Contract> findBySubscriberIdIn(Collection<String> subscriberIds);

    /** Locks the row until commit: a second change of this subscription waits, and so does charging its usage. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Contract c WHERE c.contractId = :id")
    Optional<Contract> findByIdForUpdate(Long id);

    List<Contract> findByOrderItemOrderOrderIdOrderByContractId(Long orderId);

    @Query("""
        SELECT c FROM Contract c
        WHERE (:customerId IS NULL OR c.businessEntity.businessEntityId = :customerId)
          AND (:billingAccountId IS NULL OR c.financeProfile.financeProfileId = :billingAccountId)
          AND (:subscriberId IS NULL OR c.subscriberId = :subscriberId)
    """)
    Page<Contract> search(Long customerId, Long billingAccountId, String subscriberId, Pageable page);

    /**
     * The subscriptions of a billing account that started on or before a day. Locked like in findBySubscriberOn, and
     * without joins for the same reason.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("""
        SELECT c FROM Contract c
        WHERE c.financeProfile.financeProfileId = :billingAccountId
          AND c.contractStatus IN (com.atharva.erp_telecom.salesorder.enums.ContractStatus.ACTIVE,
                                   com.atharva.erp_telecom.salesorder.enums.ContractStatus.TERMINATED)
          AND c.contractStartDate <= :day
        ORDER BY c.contractId
    """)
    List<Contract> findStartedForShare(Long billingAccountId, LocalDate day);

    /**
     * The subscription that a usage event belongs to. The day of use decides, not today's status: usage from
     * before the end of a TERMINATED subscription is still charged (KDD-82). The shared lock makes a termination
     * wait until this usage is saved, and the other way round. Usage events do not wait for each other.
     *
     * No JOIN FETCH here: Hibernate would then read first and lock in a second statement, and go on with dates it
     * read before the termination.
     */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("""
        SELECT c FROM Contract c
        WHERE c.subscriberId = :subscriberId
          AND c.contractStatus IN (com.atharva.erp_telecom.salesorder.enums.ContractStatus.ACTIVE,
                                   com.atharva.erp_telecom.salesorder.enums.ContractStatus.TERMINATED)
          AND c.contractStartDate <= :usageDate
          AND (c.contractEndDate IS NULL OR c.contractEndDate >= :usageDate)
    """)
    Optional<Contract> findBySubscriberOn(@Param("subscriberId") String subscriberId,
                                          @Param("usageDate") LocalDate usageDate);
}
