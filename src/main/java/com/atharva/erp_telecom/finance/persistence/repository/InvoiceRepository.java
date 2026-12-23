package com.atharva.erp_telecom.finance.persistence.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Order;
import com.atharva.erp_telecom.invoicing.enums.InvoiceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;


@Repository
public interface InvoiceRepository extends JpaRepository<InvoiceEntity,Long> {
    Optional<InvoiceEntity> findByInvoiceNumber(String invoiceNumber);

    /** Locks the invoice until commit, so credit notes for it are issued one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from InvoiceEntity i where i.invoiceId = :invoiceId")
    Optional<InvoiceEntity> findByIdForUpdate(Long invoiceId);

    Optional<InvoiceEntity> findByOrder(Order order);

    List<InvoiceEntity> findByBusinessEntity(BusinessEntity customer);

    List<InvoiceEntity> findByStatus(InvoiceStatus status);

    /** Usage invoices (they have a billing account) in a status, e.g. ISSUED ones left by a crash. */
    List<InvoiceEntity> findByStatusAndFinanceProfileIdNotNullOrderByInvoiceId(InvoiceStatus status);

    Optional<InvoiceEntity> findByFinanceProfileIdAndCycleEnd(Long financeProfileId, java.time.LocalDate cycleEnd);

    List<InvoiceEntity> findByInvoiceDateBetween(LocalDateTime start, LocalDateTime end);
}
