package com.atharva.erp_telecom.usage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries stuck usage every hour at minute 45, so the 00:45 run comes just before the 01:00 bill run (KDD-56).
 * Off unless photon.usage.retry.schedule.enabled=true.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.usage.retry.schedule.enabled", havingValue = "true")
public class UsageRetryJob {

    private final UsageRetryService retryService;

    @Scheduled(cron = "${photon.usage.retry.schedule.cron:0 45 * * * *}", zone = "${photon.ledger.zone:Asia/Kolkata}")
    public void retryStuck() {
        try {
            retryService.retryStuck();
        } catch (RuntimeException e) {
            log.error("Scheduled retry of stuck usage failed", e);
        }
    }
}
