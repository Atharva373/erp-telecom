package com.atharva.erp_telecom.accounting.persistence;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Proves the guarantee lives in the database, not only in Java code:
 * a second journal with the same idempotency key is rejected by the unique constraint.
 * Runs against in-memory H2 (replaces MySQL for this test only).
 */
@DataJpaTest
class JournalEntryIdempotencyConstraintTest {

    @Autowired private JournalEntryRepository repository;

    private static JournalEntryEntity journal(String key) {
        JournalEntryEntity je = new JournalEntryEntity();
        je.setEventType(AccountingEventType.AR_INVOICE);
        je.setCompanyCode("PHOTON_MH");
        je.setPostingRuleId(1L);
        je.setSourceTransactionId("INV-1001");
        je.setTotalDebit(BigDecimal.valueOf(1180));
        je.setTotalCredit(BigDecimal.valueOf(1180));
        je.setPostingDate(LocalDateTime.now());
        je.setCurrencyCode("INR");
        je.setIdempotencyKey(key);
        return je;
    }

    @Test
    void secondJournalWithSameKey_isRejectedByDatabase() {
        repository.saveAndFlush(journal("PHOTON_MH:AR_INVOICE:INV-1001"));

        assertThatThrownBy(() -> repository.saveAndFlush(journal("PHOTON_MH:AR_INVOICE:INV-1001")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void journalsWithoutKey_areAllowed_soLegacyRowsKeepWorking() {
        repository.saveAndFlush(journal(null));
        repository.saveAndFlush(journal(null));

        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void findByIdempotencyKey_returnsTheStoredJournal() {
        JournalEntryEntity saved = repository.saveAndFlush(journal("PHOTON_MH:AR_INVOICE:INV-2002"));

        assertThat(repository.findByIdempotencyKey("PHOTON_MH:AR_INVOICE:INV-2002"))
                .get()
                .extracting(JournalEntryEntity::getId)
                .isEqualTo(saved.getId());
    }
}
