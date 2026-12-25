package com.atharva.erp_telecom.finance.persistence.repository;

import com.atharva.erp_telecom.billing.FeeType;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface InvoiceItemRepository extends JpaRepository<InvoiceItemEntity, Long> {

    /** One kind of fee of one subscription, over all invoices so far. */
    record ChargedFee(Long contractId, FeeType feeType, LocalDate lastDay) {
    }

    @Query("""
        SELECT new com.atharva.erp_telecom.finance.persistence.repository.InvoiceItemRepository$ChargedFee(
            l.contractId, l.feeType, MAX(l.lastDay))
        FROM InvoiceItemEntity l
        WHERE l.contractId IN :contractIds AND l.feeType IS NOT NULL
        GROUP BY l.contractId, l.feeType
    """)
    List<ChargedFee> findChargedFees(List<Long> contractIds);

    @Query("SELECT COALESCE(SUM(l.baseAmount), 0) FROM InvoiceItemEntity l "
            + "WHERE l.invoiceEntity.invoiceId = :invoiceId AND l.feeType = :feeType")
    BigDecimal sumOfFees(Long invoiceId, FeeType feeType);
}
