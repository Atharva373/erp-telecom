package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.domain.event.InvoiceAccountingEvent;
import com.atharva.erp_telecom.accounting.engine.PostingEngine;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.factory.PostingContextFactory;
import com.atharva.erp_telecom.accounting.engine.factory.PostingContextFactoryResolver;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountingServiceIdempotencyTest {

    private static final String KEY = "PHOTON_MH:AR_INVOICE:INV-1001";

    @Mock private PostingContextFactoryResolver factoryResolver;
    @Mock private PostingContextFactory factory;
    @Mock private PostingEngine postingEngine;
    @Mock private JournalEntryRepository journalEntryRepository;

    @InjectMocks private AccountingService service;

    private InvoiceAccountingEvent event;
    private PostingContext context;

    @BeforeEach
    void setUp() {
        event = InvoiceAccountingEvent.builder()
                .sourceTransactionId("INV-1001")
                .invoiceId("INV-1001")
                .companyCode("PHOTON_MH")
                .currencyCode("INR")
                .eventType(AccountingEventType.AR_INVOICE)
                .amount(BigDecimal.valueOf(1000))
                .taxAmount(BigDecimal.valueOf(180))
                .build();
        context = PostingContext.builder()
                .sourceTransactionId("INV-1001")
                .companyCode("PHOTON_MH")
                .currencyCode("INR")
                .eventType(AccountingEventType.AR_INVOICE)
                .build();
        when(factoryResolver.resolve(event)).thenReturn(factory);
        when(factory.createContext(event)).thenReturn(context);
    }

    private static JournalEntryEntity journal(long id) {
        JournalEntryEntity je = new JournalEntryEntity();
        je.setId(id);
        je.setIdempotencyKey(KEY);
        return je;
    }

    @Test
    void firstDelivery_postsNewJournal() {
        JournalEntryEntity created = journal(1L);
        when(journalEntryRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.empty());
        when(postingEngine.post(context)).thenReturn(created);

        PostingResult result = service.process(event);

        assertThat(result.duplicate()).isFalse();
        assertThat(result.journal()).isSameAs(created);
    }

    @Test
    void replayedEvent_returnsExistingJournal_andDoesNotPostAgain() {
        JournalEntryEntity existing = journal(1L);
        when(journalEntryRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.of(existing));

        PostingResult result = service.process(event);

        assertThat(result.duplicate()).isTrue();
        assertThat(result.journal()).isSameAs(existing);
        verify(postingEngine, never()).post(any());
    }

    @Test
    void concurrentDuplicate_lostRaceOnUniqueKey_returnsWinnersJournal() {
        JournalEntryEntity winner = journal(7L);
        // First lookup: nothing yet. Second lookup (after our insert failed): the winner's row.
        when(journalEntryRepository.findByIdempotencyKey(KEY))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(postingEngine.post(context))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for key 'uk_journal_entries_idempotency_key'"));

        PostingResult result = service.process(event);

        assertThat(result.duplicate()).isTrue();
        assertThat(result.journal()).isSameAs(winner);
    }

    @Test
    void unrelatedIntegrityViolation_isRethrown_notTreatedAsDuplicate() {
        DataIntegrityViolationException notNullViolation =
                new DataIntegrityViolationException("Column 'account_code' cannot be null");
        when(journalEntryRepository.findByIdempotencyKey(KEY)).thenReturn(Optional.empty());
        when(postingEngine.post(context)).thenThrow(notNullViolation);

        assertThatThrownBy(() -> service.process(event)).isSameAs(notNullViolation);
    }
}
