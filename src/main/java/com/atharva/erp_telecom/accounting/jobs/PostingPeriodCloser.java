package com.atharva.erp_telecom.accounting.jobs;

import com.atharva.erp_telecom.accounting.enums.PeriodStatus;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodPolicyEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodRepository;
import com.atharva.erp_telecom.accounting.service.PeriodStateResolver;
import com.atharva.erp_telecom.accounting.service.PostingPeriodPolicyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Closes and locks ended posting periods when the company's PostingPeriodPolicy says so, not as soon
 * as the period ends. The gap matters: the month-end bill run starts after midnight and still has to
 * post its invoices into the month that just ended.
 *
 * A period whose policy is missing or ambiguous stays as it is and is logged: closing cannot be undone
 * (periods are never reopened), so it must not happen on a guess.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostingPeriodCloser {

    private final PostingPeriodRepository periods;
    private final PostingPeriodPolicyService policies;
    private final PeriodStateResolver stateResolver;

    /** OPEN to CLOSED once softCloseAfterMinutes have passed since the period ended. */
    public void softClose(LocalDateTime now) {
        advance(PeriodStatus.CLOSED, List.of(PeriodStatus.OPEN, PeriodStatus.BUFFER_LOCKED), now);
    }

    /** Any earlier status to LOCKED once hardLockAfterDays have passed since the period ended. */
    public void hardLock(LocalDateTime now) {
        advance(PeriodStatus.LOCKED,
                List.of(PeriodStatus.OPEN, PeriodStatus.BUFFER_LOCKED, PeriodStatus.CLOSED), now);
    }

    private void advance(PeriodStatus target, List<PeriodStatus> from, LocalDateTime now) {
        for (PostingPeriodEntity period : periods.findEnded(now, from)) {
            String companyCode = period.getCompany().getCompanyCode();
            // Each period on its own: one company with a bad policy must not stop the others.
            try {
                PostingPeriodPolicyEntity policy = policies.getEffectivePolicy(companyCode, now.toLocalDate());
                PeriodStatus due = stateResolver.resolve(period, policy, now);
                // A period due for LOCKED is also past its soft close.
                boolean reached = due == PeriodStatus.LOCKED || due == target;
                if (reached && periods.changeStatus(period.getId(), from, target) == 1) {
                    log.info("Posting period {}-{} of {} is now {}",
                            period.getFiscalYear(), period.getPostingPeriod(), companyCode, target);
                }
            } catch (RuntimeException e) {
                log.warn("Posting period {}-{} of {} not moved to {}: {}",
                        period.getFiscalYear(), period.getPostingPeriod(), companyCode, target, e.getMessage());
            }
        }
    }
}
