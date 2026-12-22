package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Nightly reconciliation at 03:00 in the ledger time zone, after the 01:00 bill run, for the day that
 * just ended (KDD-44). Off unless photon.reconciliation.schedule.enabled=true.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.reconciliation.schedule.enabled", havingValue = "true")
public class ReconciliationJob {

    private final ReconciliationService service;
    private final ZoneId ledgerZone;

    @Scheduled(cron = "${photon.reconciliation.schedule.cron:0 0 3 * * *}", zone = "${photon.ledger.zone:Asia/Kolkata}")
    public void runForYesterday() {
        LocalDate asOf = LocalDate.now(ledgerZone).minusDays(1);
        try {
            service.run(asOf);
        } catch (RuntimeException e) {
            // The run could not even be recorded, for example because the database is down.
            log.error("Scheduled reconciliation as of {} failed", asOf, e);
        }
    }
}
