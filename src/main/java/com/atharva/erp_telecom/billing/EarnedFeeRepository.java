package com.atharva.erp_telecom.billing;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface EarnedFeeRepository extends JpaRepository<EarnedFeeEntity, Long> {

    /** What all rows of one part add up to, and the latest day that one of them had. */
    record Booked(Long contractId, FeeType feeType, LocalDate firstDay, LocalDate lastDay, BigDecimal amount) {
    }

    @Query("""
        SELECT new com.atharva.erp_telecom.billing.EarnedFeeRepository$Booked(
            e.contractId, e.feeType, e.firstDay, MAX(e.lastDay), SUM(e.amount))
        FROM EarnedFeeEntity e
        WHERE e.contractId IN :contractIds AND e.firstDay <= :day
        GROUP BY e.contractId, e.feeType, e.firstDay
        ORDER BY e.contractId, e.firstDay
    """)
    List<Booked> findBooked(List<Long> contractIds, LocalDate day);

    List<EarnedFeeEntity> findByContractIdOrderById(Long contractId);

    long countByFinanceProfileId(Long financeProfileId);
}
