package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.RevenueRunService.RevenueRunResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The revenue run for the month that just ended, on the 1st at 00:30 in the ledger time zone: before the bill run
 * and the reconciliation of that night. Off unless photon.revenue.schedule.enabled=true.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.revenue.schedule.enabled", havingValue = "true")
public class RevenueRunJob {

    private final RevenueRunService service;

    @Scheduled(cron = "${photon.revenue.schedule.cron:0 30 0 1 * *}", zone = "${photon.ledger.zone:Asia/Kolkata}")
    public void runForLastMonth() {
        try {
            RevenueRunResult result = service.run(null);
            if (!result.failedAccounts().isEmpty()) {
                log.error("The revenue of {} is not complete: {} billing account(s) failed", result.upTo(),
                        result.failedAccounts().size());
            }
        } catch (RuntimeException e) {
            // Never let an exception kill the scheduler thread.
            log.error("Scheduled revenue run failed", e);
        }
    }
}
