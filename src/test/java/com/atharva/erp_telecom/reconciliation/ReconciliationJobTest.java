package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReconciliationJobTest {

    private final ZoneId ist = ZoneId.of("Asia/Kolkata");
    private final ReconciliationService service = mock(ReconciliationService.class);
    private final ReconciliationJob job = new ReconciliationJob(service, ist);

    @Test
    void checksTheDayThatJustEndedInTheLedgerZone() {
        job.runForYesterday();
        verify(service).run(LocalDate.now(ist).minusDays(1));
    }

    @Test
    void aFailedRunDoesNotEscapeTheScheduler() {
        when(service.run(any())).thenThrow(new IllegalStateException("database down"));
        job.runForYesterday();   // must not throw
        verify(service).run(any());
    }
}
