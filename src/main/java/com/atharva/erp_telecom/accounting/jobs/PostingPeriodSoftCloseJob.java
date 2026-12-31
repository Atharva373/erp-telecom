package com.atharva.erp_telecom.accounting.jobs;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class PostingPeriodSoftCloseJob {

    private final PostingPeriodCloser closer;

    public PostingPeriodSoftCloseJob(PostingPeriodCloser closer) {
        this.closer = closer;
    }

    @Scheduled(cron = "0 */5 * * * *")
    public void softClosePeriods() {
        closer.softClose(LocalDateTime.now());
    }
}
