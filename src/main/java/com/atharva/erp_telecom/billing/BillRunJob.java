package com.atharva.erp_telecom.billing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Daily bill run at 01:00 in the ledger time zone, for the day that just ended (KDD-28).
 * Off unless photon.billing.schedule.enabled=true, so local runs and tests stay quiet.
 * Running late or twice is harmless: the bill run is idempotent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.billing.schedule.enabled", havingValue = "true")
public class BillRunJob {

    private final BillRunService billRunService;
    private final ZoneId ledgerZone;

    @Scheduled(cron = "${photon.billing.schedule.cron:0 0 1 * * *}", zone = "${photon.ledger.zone:Asia/Kolkata}")
    public void runForYesterday() {
        LocalDate runDate = LocalDate.now(ledgerZone).minusDays(1);
        try {
            billRunService.run(runDate);
        } catch (RuntimeException e) {
            // Never let an exception kill the scheduler thread; tomorrow's run must still happen.
            log.error("Scheduled bill run for {} failed", runDate, e);
        }
    }
}
