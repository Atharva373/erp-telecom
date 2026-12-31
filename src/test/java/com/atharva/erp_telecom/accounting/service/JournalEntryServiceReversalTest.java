package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JournalEntryServiceReversalTest {

    @Test
    void reversalKeepsTheBillingAccount() {
        JournalEntryEntity original = new JournalEntryEntity();
        original.setId(7L);
        original.setFinanceProfileId("11");
        JournalEntryRepository repository = mock(JournalEntryRepository.class);
        when(repository.findById(7L)).thenReturn(Optional.of(original));
        when(repository.save(any())).thenAnswer(call -> call.getArgument(0));

        PostingPeriodService periods = mock(PostingPeriodService.class);
        when(periods.getRequiredOpenPeriod(any(), any())).thenReturn(new PostingPeriodEntity());

        JournalEntryEntity reversal = new JournalEntryService(repository, periods, Clock.systemUTC()).reverse(7L, "tester");

        assertThat(reversal.getReversalOf()).isEqualTo(7L);
        assertThat(reversal.getFinanceProfileId()).isEqualTo("11");
    }
}
