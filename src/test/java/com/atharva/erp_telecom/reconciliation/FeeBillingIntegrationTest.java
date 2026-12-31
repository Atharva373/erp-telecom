package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillRunResult;
import com.atharva.erp_telecom.usage.CorrectionResult;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 7 step 3: the bill run puts plan fees on the invoice. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "photon.dev.endpoints.enabled=true")
class FeeBillingIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired UsageCorrectionService corrections;

    @Test
    @WithMockUser(roles = "ADMIN")
    void feesAndUsageAreOnOneInvoiceAndEachGetsItsOwnAccount() throws Exception {
        // The example of the design, with the 5th as bill day: 5 December to 4 January is 31 days too.
        subscription(20, 5, "2026-12-15", "499.00", "500.00");
        call(20, "s20", "90", "2026-12-20");

        String first = bill("2027-01-04");
        assertThat(lines(first)).containsExactly("ONE_OFF 2026-12-15..2026-12-15 500.00",
                "MONTHLY 2026-12-15..2027-01-04 338.03", "VOICE 9.00");
        assertThat(journal(first)).containsExactly("1100 DEBIT 999.50", "1150 CREDIT 847.03", "2230 CREDIT 152.47");
        assertThat(earned(20)).containsExactly("ONE_OFF 2026-12-15..2026-12-15 500.00 on 2026-12-15",
                "MONTHLY 2026-12-15..2026-12-31 273.65 on 2026-12-31", "MONTHLY 2027-01-01..2027-01-04 64.38 on 2027-01-04");
        mvc.perform(get("/dev/billing/invoices/" + first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(999.5))
                .andExpect(jsonPath("$.lines[1].feeType").value("MONTHLY"))
                .andExpect(jsonPath("$.lines[1].subscriptionId").value(20))
                .andExpect(jsonPath("$.lines[1].description").value("Monthly fee, Postpaid 499, S-20, 2026-12-15 to 2027-01-04"))
                .andExpect(jsonPath("$.lines[1].fee").value(499.0))
                .andExpect(jsonPath("$.lines[1].amount").value(338.03))
                .andExpect(jsonPath("$.lines[2].usageType").value("VOICE"));

        assertThat(billRun.run(LocalDate.parse("2027-01-04")).invoicesCreated()).isZero();

        String second = bill("2027-02-04");   // no usage this time
        assertThat(lines(second)).containsExactly("MONTHLY 2027-01-05..2027-02-04 499.00");
        assertThat(journal(second)).containsExactly("1100 DEBIT 588.82", "1150 CREDIT 499.00", "2230 CREDIT 89.82");
        // The test base leaves one call, "late", without an invoice on purpose.
        // C16 finds other subscriptions of this class, because nobody books their month end.
        assertThat(findings("2027-02-04")).allMatch(f -> f.startsWith("C6 usage:SW1:late ")
                || f.startsWith("C16") && !f.contains("C-20:"));
    }

    @Test
    void daysThatWereNeverChargedAreOnTheNextInvoiceUpToTheEndOfService() {
        openPeriodsFromMarch();
        subscription(21, 7, "2026-11-28", "310.00", null);
        subscriptionOn(21, 22, "2026-12-07", "620.00", null);
        jdbc.update("UPDATE contracts SET contract_status = 'TERMINATED', contract_end_date = '2026-12-10' WHERE contract_id = 21");
        assertThat(lines(bill("2027-01-06"))).containsExactly(
                "MONTHLY 2026-11-28..2026-12-06 93.00",    // 310 x 9 / 30, 7 November to 6 December
                "MONTHLY 2026-12-07..2026-12-10 40.00",    // 310 x 4 / 31
                "MONTHLY 2026-12-07..2027-01-06 620.00");
        assertThat(lines(bill("2027-02-06"))).containsExactly("MONTHLY 2027-01-07..2027-02-06 620.00");
    }

    @Test
    void twoRunsAtTheSameTimeChargeAFeeOnce() throws Exception {
        subscription(23, 9, "2026-12-09", "499.00", "500.00");
        call(23, "s23", "60", "2026-12-20");
        CyclicBarrier start = new CyclicBarrier(2);
        List<CompletableFuture<BillRunResult>> runs = List.of(1, 2).stream().map(n -> CompletableFuture.supplyAsync(() -> {
            try {
                start.await();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return billRun.run(LocalDate.parse("2027-01-08"));
        })).toList();
        int created = 0;
        for (CompletableFuture<BillRunResult> run : runs) {
            created += run.get().invoicesCreated();
            assertThat(run.get().failed()).isZero();
        }
        assertThat(created).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM invoice_items WHERE contract_id = 23", Long.class)).isEqualTo(2);
        assertThat(earned(23)).hasSize(3);
    }

    @Test
    void anInvoiceLeftIssuedByACrashIsPostedWithItsFees() {
        subscription(24, 11, "2026-12-11", "100.00", "50.00");
        String invoice = bill("2027-01-10");
        jdbc.update("DELETE FROM journal_entry_lines WHERE journal_entry_id = (SELECT journal_entry_id FROM invoice WHERE invoice_number = ?)", invoice);
        jdbc.update("DELETE FROM journal_entries WHERE id = (SELECT journal_entry_id FROM invoice WHERE invoice_number = ?)", invoice);
        jdbc.update("UPDATE invoice SET status = 'ISSUED', journal_entry_id = NULL, posting_date = NULL WHERE invoice_number = ?", invoice);

        assertThat(billRun.run(LocalDate.parse("2027-01-10")).resumed()).isEqualTo(1);
        assertThat(journal(invoice)).containsExactly("1100 DEBIT 177.00", "1150 CREDIT 150.00", "2230 CREDIT 27.00");
    }

    @Test
    void withTheOldPostingRuleNothingIsInvoicedAndTheNextRunCatchesUp() {
        subscription(25, 13, "2026-12-13", "100.00", null);
        call(25, "s25", "60", "2026-12-20");
        jdbc.update("UPDATE posting_rule_lines SET amount_expression = '#AMOUNT - #MONTHLY_FEE_AMOUNT' WHERE id = 4");
        try {
            BillRunResult refused = billRun.run(LocalDate.parse("2027-01-12"));
            assertThat(refused.failed()).isEqualTo(1);
            assertThat(refused.invoicesCreated()).isZero();
        } finally {
            jdbc.update("UPDATE posting_rule_lines SET amount_expression = '#AMOUNT' WHERE id = 4");
        }
        assertThat(earned(25)).as("booked together with the invoice or not at all").isEmpty();
        assertThat(jdbc.queryForObject("SELECT status FROM mediated_usage WHERE source_event_id = 's25'", String.class)).isEqualTo("POSTED");
        assertThat(lines(bill("2027-01-12"))).containsExactly("MONTHLY 2026-12-13..2027-01-12 100.00", "VOICE 6.00");
    }

    @Test
    void aFeeThatIsNotPerMonthIsRefused() {
        subscription(26, 16, "2026-12-16", "1200.00", null);
        jdbc.update("UPDATE charge_plan SET billing_cycle = 'YEARLY' WHERE charge_plan_id = 26");
        BillRunResult refused = billRun.run(LocalDate.parse("2027-01-15"));
        assertThat(refused.failed()).isEqualTo(1);
        assertThat(refused.invoicesCreated()).isZero();
        jdbc.update("UPDATE contracts SET contract_status = 'INACTIVE' WHERE contract_id = 26");
    }

    @Test
    void cancellingACallOnAnInvoiceWithFeesCreditsOnlyTheCall() {
        subscription(27, 18, "2026-12-18", "499.00", null);
        call(27, "s27", "125", "2026-12-20");   // 12.50; the invoice is 511.50 + 92.07
        String invoice = bill("2027-01-17");
        CorrectionResult result = corrections.cancel("SW1", "s27", 1, "Test call", "test");

        // 92.07 - 18% of 499.00 (89.82) = 2.25
        assertThat(jdbc.queryForObject("SELECT amount || ' ' || igst_amount FROM credit_note WHERE credit_note_number = ?",
                String.class, result.creditNoteNumber())).isEqualTo("12.50 2.25");
        assertThat(findings("2027-01-20")).noneMatch(f -> f.contains(invoice) || f.contains("account:27"));
    }

    @Test
    void c7NoticesAFeeLineWithAnotherAmount() {
        subscription(28, 21, "2026-12-21", "499.00", null);
        String invoice = bill("2027-01-20");
        jdbc.update("UPDATE invoice_items SET base_amount = 400 WHERE contract_id = 28");
        assertThat(findings("2027-01-20")).anyMatch(f -> f.equals("C7 invoice:" + invoice
                + " Subtotal is not the sum of its 0 usage record(s) and 1 fee line(s)"));
        jdbc.update("UPDATE invoice_items SET base_amount = 499 WHERE contract_id = 28");
    }
}
