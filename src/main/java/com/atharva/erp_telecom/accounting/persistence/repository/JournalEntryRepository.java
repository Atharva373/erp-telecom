package com.atharva.erp_telecom.accounting.persistence.repository;

import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface JournalEntryRepository extends JpaRepository<JournalEntryEntity,Long> {

    List<JournalEntryEntity> findBySourceTransactionIdAndEventType(String transactionId, AccountingEventType transactionType);

    Optional<JournalEntryEntity> findByIdempotencyKey(String idempotencyKey);

    /** Without the lines: a join would read them before the lock is there. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM JournalEntryEntity j WHERE j.id = :id")
    Optional<JournalEntryEntity> findByIdForUpdate(Long id);

    // List<JournalEntryEntity> findByCompanyCodeAndPostingDateBetween(String companyId, LocalDate from, LocalDate to);
}
