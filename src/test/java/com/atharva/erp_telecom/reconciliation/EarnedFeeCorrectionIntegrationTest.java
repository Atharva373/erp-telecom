package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.RevenueRunService;
import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.salesorder.dto.TerminationRequest;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 10 step 4: a start or end in a finished month corrects its revenue at once. Today is 20 February 2027. */
@AutoConfigureMockMvc
class EarnedFeeCorrectionIntegrationTest extends ReportTestBase {

    @Autowired MockMvc mvc;
    @Autowired RevenueRunService revenueRun;
    @Autowired SubscriptionService subscriptions;

    private void earnUpTo(String... monthEnds) {
        for (String day : monthEnds) {
            assertThat(revenueRun.run(LocalDate.parse(day)).failedAccounts()).isEmpty();
        }
    }

    private void end(long id, String lastDay) {
        subscriptions.terminate(id, new TerminationRequest(LocalDate.parse(lastDay), "Moved away"), "test");
    }

    private void close(int period, Runnable work) {
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = ?", period);
        try {
            work.run();
        } finally {
            jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = ?", period);
        }
    }

    private List<String> lastJournal(long account) {
        return jdbc.queryForList("""
                SELECT l.account_code || ' ' || l.entry_type || ' ' || l.amount FROM journal_entry_lines l
                WHERE l.journal_entry_id = (SELECT MAX(id) FROM journal_entries WHERE finance_profile_id = ?)
                ORDER BY l.sort_order""", String.class, String.valueOf(account));
    }

    /** Asha of the design, with the last day entered as 25 January. */
    @Test
    void anEarlierEndTakesBackWhatWasEarnedAfterIt() {
        subscription(220, 5, "2027-01-05", "499.00", null);
        earnUpTo("2027-01-31");
        end(220, "2027-01-25");
        assertThat(earned(220)).containsExactly("MONTHLY 2027-01-05..2027-01-31 434.61 on 2027-01-31",
                "MONTHLY 2027-01-05..2027-01-25 -96.58 on 2027-01-31");
        assertThat(lastJournal(220)).containsExactly("4200 DEBIT 96.58", "1150 CREDIT 96.58");

        // Again changes nothing, and the invoice is for what is left
        end(220, "2027-01-25");
        earnUpTo("2027-01-31");
        assertThat(earned(220)).hasSize(2);
        String invoice = bill("2027-02-04");
        assertThat(lines(invoice)).containsExactly("MONTHLY 2027-01-05..2027-01-25 338.03");
        assertThat(earned(220)).hasSize(2);
        assertThat(findings("2027-02-04")).noneMatch(f -> f.contains(":220"));
    }

    @Test
    @WithMockUser(roles = "AUDITOR")
    void theListShowsEveryPartWithItsJournal() throws Exception {
        subscription(225, 7, "2027-01-07", "310.00", "50.00");
        earnUpTo("2027-01-31");
        end(225, "2027-01-26");
        Long journal = jdbc.queryForObject("SELECT MAX(journal_entry_id) FROM earned_fee WHERE contract_id = 225", Long.class);
        mvc.perform(get("/subscriptions/225/earned-fees")).andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionNumber").value("C-225"))
                .andExpect(jsonPath("$.total").value(250.00))
                .andExpect(jsonPath("$.parts.length()").value(3))
                .andExpect(jsonPath("$.parts[2].feeType").value("MONTHLY"))
                .andExpect(jsonPath("$.parts[2].lastDay").value("2027-01-26"))
                .andExpect(jsonPath("$.parts[2].amount").value(-50.00))
                .andExpect(jsonPath("$.parts[2].journalId").value(journal));
        mvc.perform(get("/subscriptions/99999/earned-fees")).andExpect(status().isNotFound());
        mvc.perform(get("/subscriptions/225/earned-fees").with(user("agent").roles("AGENT"))).andExpect(status().isForbidden());
    }

    @Test
    void anEndBeforeABookedPartTakesAllOfItBack() {
        subscription(221, 10, "2026-12-10", "310.00", "50.00");
        earnUpTo("2026-12-31", "2027-01-31");
        end(221, "2026-12-20");
        assertThat(earned(221).subList(0, 4)).containsExactlyInAnyOrder("ONE_OFF 2026-12-10..2026-12-10 50.00 on 2026-12-10",
                "MONTHLY 2026-12-10..2026-12-31 220.00 on 2026-12-31", "MONTHLY 2027-01-01..2027-01-09 90.00 on 2027-01-09",
                "MONTHLY 2027-01-10..2027-01-31 220.00 on 2027-01-31");
        assertThat(jdbc.queryForObject("SELECT SUM(amount) FROM earned_fee WHERE contract_id = 221", String.class)).isEqualTo("160.00");
        assertThat(earned(221)).hasSize(7).contains("MONTHLY 2026-12-10..2026-12-20 -110.00 on 2026-12-31");
    }

    @Test
    void aClosedMonthIsCorrectedToday() {
        subscription(222, 15, "2026-12-15", "310.00", null);
        earnUpTo("2026-12-31");
        close(1, () -> end(222, "2026-12-24"));
        assertThat(earned(222)).containsExactly("MONTHLY 2026-12-15..2026-12-31 170.00 on 2026-12-31",
                "MONTHLY 2026-12-15..2026-12-24 -70.00 on 2027-02-20");
    }

    /** The end of the service is saved also when the ledger cannot take the correction. */
    @Test
    void aCorrectionThatFailsIsBookedByTheNextRun() {
        subscription(223, 18, "2027-01-18", "310.00", null);
        earnUpTo("2027-01-31");
        jdbc.update("UPDATE posting_rules SET active = false WHERE event_type = 'REVENUE_REVERSAL'");
        end(223, "2027-01-20");
        assertThat(jdbc.queryForObject("SELECT contract_status FROM contracts WHERE contract_id = 223", String.class)).isEqualTo("TERMINATED");
        assertThat(earned(223)).hasSize(1);
        jdbc.update("UPDATE posting_rules SET active = true WHERE event_type = 'REVENUE_REVERSAL'");
        earnUpTo("2027-01-31");
        assertThat(earned(223)).hasSize(2).last().isEqualTo("MONTHLY 2027-01-18..2027-01-20 -110.00 on 2027-01-31");
    }

    /** Entered today, in service since January: January is corrected without waiting for the next run. */
    @Test
    void aLateActivationIsEarnedFromItsFirstDay() {
        subscription(224, 25, "2027-02-19", "310.00", "10.00");
        jdbc.update("""
                INSERT INTO orders (order_id, order_number, business_entity_id, finance_profile_id, status, created_on, updated_on)
                VALUES (224, 'ORD-224', 1, 224, 'CREATED', '2027-01-20', NOW())""");
        jdbc.update("""
                INSERT INTO order_items (order_item_id, order_line_item_number, order_id, product_id, charge_plan_id, quantity, price, created_on, updated_on)
                VALUES (9224, 'LINE-9224', 224, 1, 224, 1, 0, NOW(), NOW())""");
        jdbc.queryForObject("SELECT setval(pg_get_serial_sequence('contracts', 'contract_id'), 5000)", Long.class);
        long id = subscriptions.activate(224L, new ActivationRequest(List.of(
                new ActivationRequest.Line(9224L, "S-9224", null, LocalDate.parse("2027-01-25")))), "test").get(0).getContractId();
        assertThat(earned(id)).containsExactlyInAnyOrder("ONE_OFF 2027-01-25..2027-01-25 10.00 on 2027-01-25",
                "MONTHLY 2027-01-25..2027-01-31 70.00 on 2027-01-31");
    }
}
