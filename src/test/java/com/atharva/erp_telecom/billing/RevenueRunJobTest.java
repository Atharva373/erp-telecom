package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.RevenueRunService.RevenueRunResult;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RevenueRunJobTest {

    private final RevenueRunService service = mock(RevenueRunService.class);
    private final RevenueRunJob job = new RevenueRunJob(service);

    @Test
    void runsForTheLastMonth() {
        when(service.run(null)).thenReturn(new RevenueRunResult(LocalDate.parse("2027-01-31"), 1, 1, List.of()));
        job.runForLastMonth();
        verify(service).run(null);
    }

    @Test
    void aFailedRunDoesNotEscapeTheScheduler() {
        when(service.run(null)).thenThrow(new IllegalStateException("database down"));
        job.runForLastMonth();   // must not throw
        verify(service).run(null);
    }
}
