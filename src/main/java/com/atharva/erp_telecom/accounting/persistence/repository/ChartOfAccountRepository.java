package com.atharva.erp_telecom.accounting.persistence.repository;

import com.atharva.erp_telecom.accounting.persistence.config.ChartOfAccountEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface ChartOfAccountRepository extends JpaRepository<ChartOfAccountEntity,Long> {
    Optional<ChartOfAccountEntity> findByAccountCode(String accountCode);

    @Query("SELECT COUNT(l) > 0 FROM JournalEntryLineEntity l WHERE l.accountCode = :accountCode")
    boolean hasJournals(String accountCode);

    @Query("SELECT COUNT(l) > 0 FROM PostingRuleLineEntity l WHERE l.account.id = :id")
    boolean isUsedByPostingRule(Long id);
}
