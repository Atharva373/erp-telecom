package com.atharva.erp_telecom.accounting.jobs;

import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodPolicyEntity;
import com.atharva.erp_telecom.accounting.enums.PeriodStatus;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodRepository;
import com.atharva.erp_telecom.accounting.service.PeriodStateResolver;
import com.atharva.erp_telecom.accounting.service.PostingPeriodPolicyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class PostingBoundaryMonitorJob {

    private static final Logger log = LoggerFactory.getLogger(PostingBoundaryMonitorJob.class);

    private final PostingPeriodRepository periodRepo;
    private final PostingPeriodPolicyService policyService;
    private final PeriodStateResolver stateResolver;

    public PostingBoundaryMonitorJob(PostingPeriodRepository periodRepo, PostingPeriodPolicyService policyService, PeriodStateResolver stateResolver) {
        this.periodRepo = periodRepo;
        this.policyService = policyService;
        this.stateResolver = stateResolver;
    }

    @Scheduled(cron = "0 * * * * *") // every minute
    public void monitorBoundaries() {
        LocalDateTime now = LocalDateTime.now();

        List<PostingPeriodEntity> activePeriods
                = periodRepo.findRelevantPeriods(LocalDateTime.now());

        for (PostingPeriodEntity period : activePeriods) {
            // One company with bad config (e.g. no posting period policy) must not stop the check
            // for every other company, so each period is handled on its own.
            try {
                PostingPeriodPolicyEntity policy =
                        policyService.getEffectivePolicy(
                                period.getCompany().getCompanyCode(),
                                now.toLocalDate()
                        );

                PeriodStatus state =
                        stateResolver.resolve(period, policy, now);

                // Optional: log / emit metric / cache freeze flag
            } catch (RuntimeException e) {
                log.warn("Posting boundary check skipped for period id={}: {}", period.getId(), e.getMessage());
            }
        }
    }
}
