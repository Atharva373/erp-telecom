package com.atharva.erp_telecom.accounting.jobs;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class PostingPeriodHardLockJob {

    private final PostingPeriodCloser closer;

    public PostingPeriodHardLockJob(PostingPeriodCloser closer) {
        this.closer = closer;
    }

    @Scheduled(cron = "0 0 2 * * *") // daily 2 AM
    public void hardLockPeriods() {
        closer.hardLock(LocalDateTime.now());
    }
}
