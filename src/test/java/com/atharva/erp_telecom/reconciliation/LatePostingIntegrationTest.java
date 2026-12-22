package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillRunResult;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageOutcome;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Slice 4 step 2: it is 5 January 2027, December is closed and January is open. */
class LatePostingIntegrationTest extends ReconciliationTestBase {

    private static final LocalDateTime TODAY = LocalDateTime.parse("2027-01-05T10:00:00");

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            ZoneId india = ZoneId.of("Asia/Kolkata");
            return Clock.fixed(TODAY.atZone(india).toInstant(), india);
        }
    }

    @Autowired MediationService mediation;
    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;

    @BeforeEach
    void decemberClosedJanuaryOpen() {
        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW()) ON CONFLICT DO NOTHING
                """);
        setPeriod(1, "CLOSED");
        setPeriod(2, "OPEN");
    }

    private void setPeriod(long id, String status) {
        jdbc.update("UPDATE posting_periods SET status = ? WHERE id = ?", status, id);
    }

    private Map<String, Object> usage(String eventId) {
        return jdbc.queryForMap("SELECT * FROM mediated_usage WHERE source_event_id = ?", eventId);
    }

    private Map<String, Object> journal(Object id) {
        return jdbc.queryForMap("SELECT * FROM journal_entries WHERE id = ?", id);
    }

    private static LocalDateTime time(Object column) {
        return ((java.sql.Timestamp) column).toLocalDateTime();
    }

    private void assertBalancedOn(String... days) {
        for (String day : days) {
            assertThat(balanceCheck.run(ReconciliationScope.of(LocalDate.parse(day), Instant.now(), ledgerZone)))
                    .as("1150 on " + day).isEmpty();
        }
    }

    @Test
    void lateUsageIsPostedTodayAndEveryDayStillBalances() {
        assertThat(send("after-close", UsageType.VOICE, "100", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.POSTED);

        Map<String, Object> row = usage("after-close");
        assertThat(((java.sql.Timestamp) row.get("occurred_at")).toInstant()).isEqualTo("2026-12-10T10:15:30Z");
        assertThat(time(row.get("posting_date"))).isEqualTo(TODAY);
        assertThat(journal(row.get("journal_entry_id")))
                .containsEntry("fiscal_year", 2027).containsEntry("posting_period", 1);
        assertBalancedOn("2026-12-20", "2026-12-31", "2027-01-04", "2027-01-05", "2027-01-31");

        // Arrived in December but could only be posted in January: the January bill run owns it.
        jdbc.update("UPDATE mediated_usage SET created_on = '2026-12-11 09:00:00' WHERE source_event_id = 'after-close'");
        assertThat(findings("2027-01-31")).noneMatch(f -> f.recordRef().endsWith("after-close"));
        assertThat(findings("2027-02-02")).anyMatch(f -> f.check() == CheckCode.C6_POSTED_NOT_BILLED
                && f.recordRef().endsWith("after-close"));
    }

    private List<Finding> findings(String asOf) {
        return recordChecks.run(ReconciliationScope.of(LocalDate.parse(asOf), Instant.now(), ledgerZone));
    }

    @Test
    void anInvoiceLeftIssuedWhenItsPeriodClosedIsPostedToday() {
        // The December run crashed before posting, and December has closed since.
        jdbc.update("DELETE FROM journal_entry_lines WHERE journal_entry_id = (SELECT journal_entry_id FROM invoice)");
        jdbc.update("DELETE FROM journal_entries WHERE event_type = 'INVOICE_GENERATED'");
        jdbc.update("UPDATE invoice SET status = 'ISSUED', journal_entry_id = NULL, posting_date = NULL");

        BillRunResult run = billRun.run(LocalDate.parse("2027-01-04"));   // no cycle ends: only the resume

        assertThat(run.resumed()).isEqualTo(1);
        assertThat(run.failed()).isZero();
        Map<String, Object> invoice = jdbc.queryForMap("SELECT * FROM invoice");
        assertThat(invoice.get("status")).isEqualTo("POSTED");
        assertThat(time(invoice.get("invoice_date"))).isEqualTo("2026-12-31T23:59:59");
        assertThat(time(invoice.get("posting_date"))).isEqualTo(TODAY);
        assertBalancedOn("2026-12-31", "2027-01-04", "2027-01-05");
    }

    @Test
    void nothingIsPostedWhenTodayIsClosedToo() {
        setPeriod(2, "CLOSED");
        assertThatThrownBy(() -> send("both-closed", UsageType.VOICE, "100", UsageUnit.SECONDS))
                .isInstanceOf(IllegalPostingRuleException.class).hasMessageContaining("closed");
        assertThat(usage("both-closed").get("status")).isEqualTo("RATED");
        assertBalancedOn("2026-12-31", "2027-01-05");

        // Sent again once January is open: the saved row is posted, not rated a second time.
        setPeriod(2, "OPEN");
        assertThat(send("both-closed", UsageType.VOICE, "100", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.POSTED);
        assertThat(time(usage("both-closed").get("posting_date"))).isEqualTo(TODAY);
    }

    @Test
    void usageInAPeriodNobodySetUpIsNotMovedToToday() {
        UsageEvent november = new UsageEvent(1, "november", "SW1", "PHOTON_MH", "SUB-1001", UsageType.VOICE,
                new BigDecimal("100"), UsageUnit.SECONDS, Instant.parse("2026-11-10T10:15:30Z"));
        assertThatThrownBy(() -> pipeline.handle(november))
                .isInstanceOf(IllegalPostingRuleException.class).hasMessageContaining("not configured");
        assertThat(usage("november").get("status")).isEqualTo("RATED");
    }

    @Test
    void aWorkerFinishingLateCannotUndoBilled() {
        Map<String, Object> billed = usage("call-1");
        mediation.markPosted((Long) billed.get("id"), 999L, TODAY);
        assertThat(usage("call-1")).isEqualTo(billed);
        assertThat(billed.get("status")).isEqualTo("BILLED");
    }
}
