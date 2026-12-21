package com.atharva.erp_telecom.billing;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BillRunJobTest {

    private final ZoneId ist = ZoneId.of("Asia/Kolkata");
    private final BillRunService service = mock(BillRunService.class);
    private final BillRunJob job = new BillRunJob(service, ist);

    @Test
    void billsTheDayThatJustEndedInTheLedgerZone() {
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
