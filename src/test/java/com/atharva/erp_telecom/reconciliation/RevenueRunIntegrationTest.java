package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.RevenueRunService;
import com.atharva.erp_telecom.billing.RevenueRunService.RevenueRunResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 10 step 3: fees are revenue of the month, before the invoice is there. Today is 20 February 2027. */
@AutoConfigureMockMvc
class RevenueRunIntegrationTest extends ReportTestBase {

    @Autowired MockMvc mvc;
    @Autowired RevenueRunService revenueRun;

    private static final LocalDate DECEMBER = LocalDate.parse("2026-12-31");
    private static final LocalDate JANUARY = LocalDate.parse("2027-01-31");

    private String unbilled(long account, String day) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE l.entry_type WHEN 'DEBIT' THEN l.amount ELSE -l.amount END), 0)::numeric(15,2)
                FROM journal_entry_lines l JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code = '1150' AND j.finance_profile_id = ? AND j.posting_date < ?::date + 1""",
                String.class, String.valueOf(account), day);
    }

    /** Asha of the design: the month end and the bill run take turns. */
    @Test
    void theExampleOfTheDesign() {
        subscription(200, 5, "2026-12-15", "499.00", "500.00");
        assertThat(revenueRun.run(DECEMBER).failedAccounts()).isEmpty();
        bill("2027-01-04");
        assertThat(unbilled(200, "2026-12-31")).isEqualTo("773.65");
        assertThat(unbilled(200, "2027-01-04")).isEqualTo("0.00");
        assertThat(revenueRun.run(JANUARY).failedAccounts()).isEmpty();
        assertThat(unbilled(200, "2027-01-31")).isEqualTo("434.61");
        String invoice = bill("2027-02-04");
        assertThat(journal(invoice)).containsExactly("1100 DEBIT 588.82", "1150 CREDIT 499.00", "2230 CREDIT 89.82");
        assertThat(unbilled(200, "2027-02-04")).isEqualTo("0.00");
        assertThat(earned(200)).containsExactly(
                "ONE_OFF 2026-12-15..2026-12-15 500.00 on 2026-12-15",
                "MONTHLY 2026-12-15..2026-12-31 273.65 on 2026-12-31",
                "MONTHLY 2027-01-01..2027-01-04 64.38 on 2027-01-04",
                "MONTHLY 2027-01-05..2027-01-31 434.61 on 2027-01-31",
                "MONTHLY 2027-02-01..2027-02-04 64.39 on 2027-02-04");
        assertThat(findings("2027-02-04")).noneMatch(f -> f.contains(":200"));

        // Again, also for a month that is long over: nothing is missing
        assertThat(revenueRun.run(DECEMBER)).satisfies(r -> assertThat(r.failedAccounts()).isEmpty());
        revenueRun.run(JANUARY);
        assertThat(earned(200)).hasSize(5);
    }

    @Test
    void aMissedMonthIsBookedOnItsOwnDay() {
        subscription(201, 20, "2026-12-20", "310.00", null);
        revenueRun.run(JANUARY);
        assertThat(earned(201)).containsExactly("MONTHLY 2026-12-20..2026-12-31 120.00 on 2026-12-31",
                "MONTHLY 2027-01-01..2027-01-19 190.00 on 2027-01-19", "MONTHLY 2027-01-20..2027-01-31 120.00 on 2027-01-31");
    }

    @Test
    void theSubscriptionsOfOneAccountShareAJournal() {
        subscription(202, 1, "2027-01-01", "100.00", null);
        subscriptionOn(202, 203, "2027-01-31", "200.00", "50.00");
        revenueRun.run(JANUARY);
        assertThat(jdbc.queryForList("""
                SELECT l.account_code || ' ' || l.entry_type || ' ' || l.amount FROM journal_entry_lines l
                JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE j.finance_profile_id = '202' ORDER BY j.id, l.sort_order""", String.class))
                .containsExactly("1150 DEBIT 156.45", "4200 CREDIT 106.45", "4300 CREDIT 50.00");
    }

    @Test
    void twoRunsAtTheSameTimeBookOnce() {
        subscription(204, 14, "2027-01-14", "310.00", "10.00");
        List<CompletableFuture<RevenueRunResult>> runs = Stream.generate(() -> CompletableFuture.supplyAsync(() -> revenueRun.run(JANUARY)))
                .limit(4).toList();
        assertThat(runs.stream().map(CompletableFuture::join)).allMatch(r -> r.failedAccounts().isEmpty());
        assertThat(earned(204)).hasSize(2);
    }

    @Test
    void oneFailureDoesNotStopTheOthers() {
        subscription(205, 12, "2027-01-12", "1200.00", null);
        subscription(206, 12, "2027-01-12", "310.00", null);
        jdbc.update("UPDATE charge_plan SET billing_cycle = 'YEARLY' WHERE charge_plan_id = 205");
        assertThat(revenueRun.run(JANUARY).failedAccounts()).containsExactly(205L);
        assertThat(earned(205)).isEmpty();
        assertThat(earned(206)).hasSize(1);
        jdbc.update("UPDATE charge_plan SET billing_cycle = 'MONTHLY' WHERE charge_plan_id = 205");
        assertThat(revenueRun.run(JANUARY).failedAccounts()).isEmpty();
        assertThat(earned(205)).hasSize(1);
    }

    @Test
    void aClosedMonthIsBookedToday() {
        subscription(207, 25, "2026-12-25", "310.00", null);
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = 1");
        try {
            revenueRun.run(DECEMBER);
        } finally {
            jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 1");
        }
        assertThat(earned(207)).containsExactly("MONTHLY 2026-12-25..2026-12-31 70.00 on 2027-02-20");
    }

    @Test
    @WithMockUser(roles = "FINANCE")
    void withoutADayItIsTheLastMonth() throws Exception {
        mvc.perform(post("/revenue/runs")).andExpect(status().isOk()).andExpect(jsonPath("$.upTo").value("2027-01-31"));
        for (String wrong : List.of("2027-02-28", "2027-01-30")) {
            mvc.perform(post("/revenue/runs").param("upTo", wrong)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("the latest is 2027-01-31")));
        }
    }

    @Test
    @WithMockUser(roles = "AUDITOR")
    void anAuditorCannotStartIt() throws Exception {
        mvc.perform(post("/revenue/runs")).andExpect(status().isForbidden());
    }
}
