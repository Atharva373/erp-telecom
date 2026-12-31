package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.enums.PeriodStatus;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * Which date a journal gets when its own date may lie in a period that has already closed (KDD-48).
 *
 * <ul>
 *   <li>Its own date while that period is not closed.</li>
 *   <li>Today, once that period is CLOSED or LOCKED and today's period is OPEN. Closed periods stay closed,
 *       and a balance already reported for a past day never changes.</li>
 *   <li>Otherwise its own date, which the posting engine then refuses with the reason. That includes a
 *       period nobody set up: a setup mistake to fix, not a reason to move the posting.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostingDateRule {

    private final PostingPeriodRepository periods;
    private final Clock ledgerClock;

    public LocalDateTime dateFor(String companyCode, LocalDateTime ownDate) {
        PeriodStatus own = status(companyCode, ownDate.toLocalDate());
        if (own != PeriodStatus.CLOSED && own != PeriodStatus.LOCKED) {
            return ownDate;
        }
        LocalDateTime today = today();
        if (status(companyCode, today.toLocalDate()) != PeriodStatus.OPEN) {
            return ownDate;
        }
        log.info("Period of {} is {} for {}; posting on {} instead", ownDate.toLocalDate(), own, companyCode, today);
        return today;
    }

    /** Now in the ledger's zone, in whole seconds like the dates of usage. */
    public LocalDateTime today() {
        return LocalDateTime.now(ledgerClock).truncatedTo(ChronoUnit.SECONDS);
    }

    /** NULL when no period covers the date. */
    private PeriodStatus status(String companyCode, LocalDate date) {
        PostingPeriodEntity period = periods.getRequiredPeriod(companyCode, date.atStartOfDay());
        return period == null ? null : period.getStatus();
    }
}
