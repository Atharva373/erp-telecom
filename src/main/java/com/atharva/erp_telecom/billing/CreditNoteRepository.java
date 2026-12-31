package com.atharva.erp_telecom.billing;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CreditNoteRepository extends JpaRepository<CreditNoteEntity, Long> {

    List<CreditNoteEntity> findByInvoiceIdOrderById(Long invoiceId);

    List<CreditNoteEntity> findByFinanceProfileId(Long financeProfileId);

    List<CreditNoteEntity> findByUsageIdIn(Collection<Long> usageIds);

    Optional<CreditNoteEntity> findByCreditNoteNumber(String creditNoteNumber);
}
