package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.enums.PeriodStatus;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostingDateRuleTest {

    private static final LocalDateTime USED = LocalDateTime.parse("2026-12-10T15:45:30");
    // 20:00 UTC on 4 January is already 5 January in the ledger zone.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-04T20:00:00.123Z"), ZoneId.of("Asia/Kolkata"));
    private static final LocalDateTime TODAY = LocalDateTime.parse("2027-01-05T01:30:00");

    private final PostingPeriodRepository periods = mock(PostingPeriodRepository.class);
    private final PostingDateRule rule = new PostingDateRule(periods, CLOCK);

    private void period(LocalDateTime date, PeriodStatus status) {
        PostingPeriodEntity period = new PostingPeriodEntity();
        period.setStatus(status);
        when(periods.getRequiredPeriod("PHOTON_MH", date.toLocalDate().atStartOfDay())).thenReturn(period);
    }

    @ParameterizedTest
    @CsvSource({
            "OPEN,          OPEN,   false",
            "CLOSED,        OPEN,   true",
            "LOCKED,        OPEN,   true",
            "BUFFER_LOCKED, OPEN,   false",   // about to close, not closed: the engine refuses it for now
            "CLOSED,        CLOSED, false",
    })
    void movesToTodayOnlyFromAClosedPeriodToAnOpenOne(PeriodStatus own, PeriodStatus today, boolean moved) {
        period(USED, own);
        period(TODAY, today);
        assertThat(rule.dateFor("PHOTON_MH", USED)).isEqualTo(moved ? TODAY : USED);
    }

    @Test
    void aPeriodNobodySetUpDoesNotMoveThePosting() {
        period(TODAY, PeriodStatus.OPEN);
        assertThat(rule.dateFor("PHOTON_MH", USED)).isEqualTo(USED);
    }

    @Test
    void staysWhenTodayHasNoPeriod() {
        period(USED, PeriodStatus.CLOSED);
        assertThat(rule.dateFor("PHOTON_MH", USED)).isEqualTo(USED);
    }
}
