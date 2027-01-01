package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.accounting.domain.event.UsageAccountingEvent;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.accounting.service.PostingResult;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.mediation.MediationStatus;
import com.atharva.erp_telecom.mediation.PayloadHash;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UsagePipelineTest {

    @Mock MediationService mediation;
    @Mock AccountingService accounting;
    @Mock PostingDateRule postingDates;
    @Mock PlatformTransactionManager transactions;

    UsagePipeline pipeline;
    static final LocalDateTime JOURNAL_DATE = LocalDateTime.of(2027, 1, 5, 10, 0);
    final UsageEvent event = UsageEventTest.event("125");

    @BeforeEach
    void setUp() {
        pipeline = new UsagePipeline(mediation, accounting, postingDates, ZoneId.of("Asia/Kolkata"),
                new TransactionTemplate(transactions));
        // By default every period is open: each date is kept.
        lenient().when(postingDates.dateFor(any(), any())).thenAnswer(call -> call.getArgument(1));
    }

    private MediatedUsageEntity row(MediationStatus status) {
        MediatedUsageEntity row = new MediatedUsageEntity();
        row.setId(7L);
        row.setSourceSystem(event.sourceSystem());
        row.setSourceEventId(event.eventId());
        row.setPayloadHash(PayloadHash.of(event));
        row.setCompanyCode("PHOTON_MH");
        row.setCurrencyCode("INR");
        row.setFinanceProfileId(11L);
        row.setSubscriberId(event.subscriberId());
        row.setAmount(new BigDecimal("12.50"));
        row.setOccurredAt(event.occurredAt());
        row.setStatus(status);
        return row;
    }

    private static JournalEntryEntity journal(long id) {
        JournalEntryEntity je = new JournalEntryEntity();
        je.setId(id);
        je.setPostingDate(JOURNAL_DATE);
        return je;
    }

    @Test
    void newEventIsRatedPostedAndMarked() {
        when(mediation.find(event)).thenReturn(Optional.empty());
        when(mediation.mediateAndRate(event)).thenReturn(row(MediationStatus.RATED));
        when(accounting.postInTransaction(any())).thenReturn(journal(99L));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.POSTED);

        ArgumentCaptor<UsageAccountingEvent> posted = ArgumentCaptor.forClass(UsageAccountingEvent.class);
        verify(accounting).postInTransaction(posted.capture());
        verify(transactions, times(1)).commit(any());
        assertThat(posted.getValue().getSourceTransactionId()).isEqualTo("SWITCH-PUNE-01:evt-1");
        assertThat(posted.getValue().getAmount()).isEqualByComparingTo("12.50");
        // 10:15:30Z is 15:45:30 in India: the posting date uses the ledger zone
        assertThat(posted.getValue().getPostingDate()).isEqualTo(LocalDateTime.of(2026, 12, 10, 15, 45, 30));
        verify(mediation).markPosted(7L, 99L, JOURNAL_DATE);
    }

    @Test
    void aFailedPostingLeavesThePricedRowForLater() {
        when(mediation.find(event)).thenReturn(Optional.empty());
        when(mediation.mediateAndRate(event)).thenReturn(row(MediationStatus.RATED));
        when(accounting.postInTransaction(any())).thenThrow(new IllegalStateException("No open period"));
        when(accounting.process(any())).thenThrow(new IllegalStateException("No open period"));

        assertThatThrownBy(() -> pipeline.handle(event)).hasMessage("No open period");

        // First in the transaction that is rolled back, then in one of its own.
        verify(transactions).rollback(any());
        verify(mediation, times(2)).mediateAndRate(event);
        verify(mediation, never()).markPosted(any(), any(), any());
    }

    @Test
    void anInvalidEventIsRefusedAtOnce() {
        when(mediation.find(event)).thenReturn(Optional.empty());
        when(mediation.mediateAndRate(event)).thenThrow(new InvalidUsageEventException("No subscription"));

        assertThatThrownBy(() -> pipeline.handle(event)).isInstanceOf(InvalidUsageEventException.class);
        verify(mediation, times(1)).mediateAndRate(event);
    }

    @Test
    void alreadyPostedEventDoesNothing() {
        when(mediation.find(event)).thenReturn(Optional.of(row(MediationStatus.POSTED)));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.DUPLICATE);

        verify(mediation, never()).mediateAndRate(any());
        verifyNoInteractions(accounting);
    }

    @Test
    void alreadyBilledEventDoesNothing() {
        // Redelivered after the bill run: must not re-rate, re-post or touch the invoice.
        when(mediation.find(event)).thenReturn(Optional.of(row(MediationStatus.BILLED)));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.DUPLICATE);

        verify(mediation, never()).mediateAndRate(any());
        verifyNoInteractions(accounting);
    }

    @Test
    void ratedButUnpostedRowResumesPostingWithoutReRating() {
        // Crash after step 1 committed: the row exists in RATED.
        when(mediation.find(event)).thenReturn(Optional.of(row(MediationStatus.RATED)));
        when(accounting.process(any())).thenReturn(PostingResult.posted(journal(99L)));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.POSTED);

        verify(mediation, never()).mediateAndRate(any());
        verify(mediation).markPosted(7L, 99L, JOURNAL_DATE);
    }

    @Test
    void crashAfterPostingResumesAsDuplicate() {
        // Journal was committed but the row was never marked POSTED.
        when(mediation.find(event)).thenReturn(Optional.of(row(MediationStatus.RATED)));
        when(accounting.process(any())).thenReturn(PostingResult.duplicate(journal(99L)));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.DUPLICATE);
        verify(mediation).markPosted(7L, 99L, JOURNAL_DATE);
    }

    @Test
    void concurrentInsertIsResolvedByReReading() {
        when(mediation.find(event))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(row(MediationStatus.POSTED)));
        when(mediation.mediateAndRate(event)).thenThrow(new DataIntegrityViolationException("uk_mediated_usage_source"));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.DUPLICATE);
        verifyNoInteractions(accounting);
    }

    @Test
    void otherConstraintViolationsAreNotSwallowed() {
        when(mediation.find(event)).thenReturn(Optional.empty());
        when(mediation.mediateAndRate(event)).thenThrow(new DataIntegrityViolationException("some NOT NULL column"));

        assertThatThrownBy(() -> pipeline.handle(event)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void sameKeyDifferentPayloadIsCountedAndFirstVersionKept() {
        MediatedUsageEntity existing = row(MediationStatus.POSTED);
        existing.setPayloadHash(PayloadHash.of(UsageEventTest.event("999")));
        when(mediation.find(event)).thenReturn(Optional.of(existing));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.DUPLICATE);
        verify(mediation).recordConflict(7L, event);
    }

    @Test
    void zeroRatedEventIsNotPosted() {
        when(mediation.find(event)).thenReturn(Optional.empty());
        when(mediation.mediateAndRate(event)).thenReturn(row(MediationStatus.ZERO_RATED));

        assertThat(pipeline.handle(event)).isEqualTo(UsageOutcome.ZERO_RATED);
        verifyNoInteractions(accounting);
    }
}
