package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.usage.CorrectionResult;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice 4 step 7: a wrong charge that is on an invoice gets a credit note. Today is 5 January 2027. Tests that
 * need their own invoice bill the next month. Every test ends with the full reconciliation finding nothing.
 */
@AutoConfigureMockMvc
@Sql(scripts = {"/usage-slice1-seed.sql", "/billing-seed.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class CreditNoteIntegrationTest extends ReconciliationTestBase {

    private static final Instant USED_ON = Instant.parse("2026-12-10T10:15:30Z");

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired UsageCorrectionService service;
    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;

    private LocalDate lastBilled = YEAR_END;

    @AfterEach
    void theBooksStillAgree() {
        assertThat(findings(YEAR_END)).isEmpty();
        assertThat(findings(LocalDate.parse("2027-01-05"))).isEmpty();
        assertThat(findings(lastBilled)).isEmpty();
    }

    private List<Finding> findings(LocalDate asOf) {
        ReconciliationScope scope = ReconciliationScope.of(asOf, Instant.now(), ledgerZone);
        List<Finding> all = new ArrayList<>(recordChecks.run(scope));
        all.addAll(balanceCheck.run(scope));
        // The months go by without a real clock, so C6 cannot know which bill run a row should have been in.
        all.removeIf(f -> f.check() == CheckCode.C6_POSTED_NOT_BILLED);
        return all;
    }

    private void charge(String eventId, String seconds) {
        send(eventId, UsageType.VOICE, seconds, UsageUnit.SECONDS);
    }

    /** Bills account 11 for the month after the last one, and returns the invoice. */
    private Map<String, Object> billNextMonth() {
        LocalDate first = lastBilled.plusDays(1);
        lastBilled = first.plusMonths(1).minusDays(1);
        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (?, 1, ?, ?, 'OPEN', ?, ?, NOW()) ON CONFLICT DO NOTHING
                """, first.getMonthValue() + 1, first.getYear(), first.getMonthValue(),
                first.atStartOfDay(), lastBilled.atTime(23, 59, 59));
        assertThat(billRun.run(lastBilled).failed()).isZero();
        return jdbc.queryForMap("SELECT * FROM invoice WHERE finance_profile_id = 11 AND cycle_end = ?", lastBilled);
    }

    private static UsageEvent call(String eventId, String seconds) {
        return new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "SUB-1001", UsageType.VOICE,
                new BigDecimal(seconds), UsageUnit.SECONDS, USED_ON);
    }

    private CorrectionResult cancel(String eventId) {
        return service.cancel("SW1", eventId, 1, "Test call", "asha");
    }

    private Map<String, Object> creditNote(String number) {
        return jdbc.queryForMap("SELECT * FROM credit_note WHERE credit_note_number = ?", number);
    }

    private List<String> journalLines(Object journalId) {
        return jdbc.queryForList("SELECT entry_type || ' ' || account_code || ' ' || amount FROM journal_entry_lines "
                + "WHERE journal_entry_id = ? ORDER BY sort_order", String.class, journalId);
    }

    /** Everything credited on one invoice: amount, CGST, SGST, IGST, total. */
    private List<BigDecimal> credited(Object invoiceId) {
        return jdbc.queryForObject("SELECT SUM(amount), SUM(cgst_amount), SUM(sgst_amount), SUM(igst_amount), "
                        + "SUM(total_amount) FROM credit_note WHERE invoice_id = ?",
                (rs, n) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4),
                        rs.getBigDecimal(5)), invoiceId);
    }

    private static List<BigDecimal> charged(Map<String, Object> invoice) {
        return List.of((BigDecimal) invoice.get("sub_total"), (BigDecimal) invoice.get("cgst_amount"),
                (BigDecimal) invoice.get("sgst_amount"), (BigDecimal) invoice.get("igst_amount"),
                (BigDecimal) invoice.get("total_amount"));
    }

    /** The worked example of the design: 12.50 on the December invoice of 21.83 should have been 10.00. */
    @Test
    @WithMockUser(roles = "ADMIN")
    void aWrongInvoicedChargeIsCreditedWithItsGstAndTheRightOneIsBilledNext() throws Exception {
        CorrectionResult result = service.correct(call("call-1", "100"), 1, false, "Wrong duration", "asha");
        assertThat(result.newAmount()).isEqualByComparingTo("10.00");

        Map<String, Object> note = creditNote(result.creditNoteNumber());
        assertThat(journalLines(note.get("journal_entry_id"))).containsExactly(
                "DEBIT 1150 12.50", "DEBIT 2210 1.13", "DEBIT 2220 1.12", "CREDIT 1100 14.75");
        mvc.perform(get("/dev/billing/invoices/INV-PHOTON_MH-000001")).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(21.83))
                .andExpect(jsonPath("$.creditNotes.length()").value(1))
                .andExpect(jsonPath("$.totalAfterCredits").value(7.08));
        mvc.perform(get("/dev/billing/credit-notes/" + result.creditNoteNumber())).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(14.75))
                .andExpect(jsonPath("$.journal.balanced").value(true));
        mvc.perform(get("/dev/billing/credit-notes/CN-NONE")).andExpect(status().isNotFound());
        mvc.perform(get("/dev/usage/corrections").param("sourceSystem", "SW1").param("eventId", "call-1"))
                .andExpect(jsonPath("$[0].creditNoteNumber").value(result.creditNoteNumber()))
                .andExpect(jsonPath("$[1].creditNoteNumber").isEmpty());
        theBooksStillAgree();

        Map<String, Object> next = billNextMonth();
        assertThat(jdbc.queryForObject("SELECT status FROM mediated_usage WHERE source_event_id = 'call-1' "
                + "AND version = 2 AND billed_invoice_id = ?", String.class, next.get("invoice_id"))).isEqualTo("BILLED");
    }

    @Test
    void creditingEveryChargeGivesBackExactlyTheGstOfTheInvoice() {
        // 18% of 0.10 rounds to 0.02 three times, but the invoice charged 0.05 on 0.30.
        List.of("p1", "p2", "p3").forEach(id -> charge(id, "1"));
        Map<String, Object> invoice = billNextMonth();
        List.of("p1", "p2", "p3").forEach(this::cancel);
        // Whatever other tests left unbilled is on this invoice too.
        jdbc.queryForList("SELECT source_event_id FROM mediated_usage WHERE billed_invoice_id = ? AND status = 'BILLED' "
                        + "AND version = 1", String.class, invoice.get("invoice_id")).forEach(this::cancel);
        jdbc.queryForList("SELECT source_event_id FROM mediated_usage WHERE billed_invoice_id = ? AND status = 'BILLED'",
                String.class, invoice.get("invoice_id")).forEach(id -> service.cancel("SW1", id, 2, "Test call", "asha"));

        assertThat(credited(invoice.get("invoice_id"))).usingElementComparator(BigDecimal::compareTo)
                .isEqualTo(charged(invoice));
    }

    @Test
    void creditNotesForOneInvoiceAtTheSameMomentDoNotCreditTooMuchGst() {
        List<String> ids = IntStream.range(0, 8).mapToObj(i -> "same-" + i).toList();
        ids.forEach(id -> charge(id, "1"));
        Map<String, Object> invoice = billNextMonth();
        ids.stream().map(id -> CompletableFuture.runAsync(() -> cancel(id))).toList().forEach(CompletableFuture::join);

        // One after the other or all at once must give the same: the tax of the invoice minus the tax of the rest.
        BigDecimal left = ((BigDecimal) invoice.get("sub_total")).subtract(new BigDecimal("0.80"));
        BigDecimal taxLeft = left.multiply(new BigDecimal("0.18")).setScale(2, RoundingMode.HALF_UP);
        List<BigDecimal> credited = credited(invoice.get("invoice_id"));
        assertThat(credited.get(1).add(credited.get(2)))
                .isEqualByComparingTo(((BigDecimal) invoice.get("tax_total")).subtract(taxLeft));
    }

    @Test
    void eightClicksGiveOneCreditNote() {
        charge("clicks", "100");
        billNextMonth();
        List<CompletableFuture<Boolean>> clicks = IntStream.range(0, 8).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
            try {
                cancel("clicks");
                return true;
            } catch (RepairRefusedException e) {
                return false;
            }
        })).toList();
        assertThat(clicks.stream().filter(CompletableFuture::join)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_note c JOIN mediated_usage m ON m.id = c.usage_id "
                + "WHERE m.source_event_id = 'clicks'", Long.class)).isEqualTo(1);
    }

    @Test
    void anInterStateInvoiceIsCreditedWithIgstEvenAfterTheCustomerMoved() {
        pipeline.handle(new UsageEvent(1, "igst", "SW1", "PHOTON_MH", "SUB-2001", UsageType.VOICE,
                new BigDecimal("125"), UsageUnit.SECONDS, USED_ON));
        assertThat(billRun.run(LocalDate.parse("2027-01-14")).failed()).isZero();
        jdbc.update("UPDATE finance_profile SET place_of_supply_state_code = '27' WHERE finance_profile_id = 12");

        Map<String, Object> note = creditNote(cancel("igst").creditNoteNumber());
        assertThat(journalLines(note.get("journal_entry_id")))
                .containsExactly("DEBIT 1150 12.50", "DEBIT 2230 2.25", "CREDIT 1100 14.75");
        jdbc.update("UPDATE finance_profile SET place_of_supply_state_code = '29' WHERE finance_profile_id = 12");
    }

    @Test
    void nothingChangesWhenTheCreditNoteCannotBePosted() {
        String state = "SELECT (SELECT COUNT(*) FROM credit_note) || ' ' || (SELECT COUNT(*) FROM journal_entries) || ' ' "
                + "|| (SELECT COUNT(*) FROM journal_entries WHERE reversed) || ' ' "
                + "|| (SELECT status FROM mediated_usage WHERE source_event_id = 'call-2')";
        String before = jdbc.queryForObject(state, String.class);

        jdbc.update("UPDATE posting_rules SET active = false WHERE id = 3");
        try {
            assertThatThrownBy(() -> cancel("call-2")).isInstanceOf(RepairRefusedException.class)
                    .hasMessageContaining("No posting rule found");
        } finally {
            jdbc.update("UPDATE posting_rules SET active = true WHERE id = 3");
        }
        assertThat(jdbc.queryForObject(state, String.class)).isEqualTo(before).endsWith("BILLED");

        Long journal = jdbc.queryForObject("SELECT journal_entry_id FROM invoice WHERE cycle_end = '2026-12-31'", Long.class);
        jdbc.update("UPDATE invoice SET journal_entry_id = NULL WHERE cycle_end = '2026-12-31'");
        try {
            assertThatThrownBy(() -> cancel("call-2")).isInstanceOf(RepairRefusedException.class)
                    .hasMessageContaining("not in the ledger yet");
        } finally {
            jdbc.update("UPDATE invoice SET journal_entry_id = ? WHERE cycle_end = '2026-12-31'", journal);
        }
        assertThat(jdbc.queryForObject(state, String.class)).isEqualTo(before);
    }

    @Test
    void theChecksNoticeAWrongCreditNote() {
        charge("broken", "100");
        billNextMonth();
        String number = cancel("broken").creditNoteNumber();
        String where = " WHERE credit_note_number = '" + number + "'";
        String journal = " WHERE id = (SELECT journal_entry_id FROM credit_note" + where + ")";

        assertThat(whenBroken("UPDATE journal_entries SET idempotency_key = 'X'" + journal)).hasSize(2)
                .anySatisfy(f -> assertThat(f).isEqualTo("C8 credit-note:" + number + " Has no journal"))
                .anySatisfy(f -> assertThat(f).startsWith("C8 journal:").contains("Credit note journal without a credit note"));
        assertThat(whenBroken("UPDATE journal_entries SET total_debit = 99" + journal)).singleElement().asString()
                .startsWith("C8 credit-note:" + number).endsWith("has another amount");
        assertThat(whenBroken("UPDATE credit_note SET invoice_id = invoice_id + 1000" + where)).singleElement().asString()
                .startsWith("C7 usage:SW1:broken").contains("has another invoice or amount");
        assertThat(whenBroken("UPDATE mediated_usage SET status = 'BILLED' WHERE source_event_id = 'broken'"))
                .anySatisfy(f -> assertThat(f).startsWith("C7 usage:SW1:broken").endsWith("but still BILLED"));
        assertThat(whenBroken("DELETE FROM credit_note" + where))
                .anySatisfy(f -> assertThat(f).startsWith("C7 usage:SW1:broken").endsWith("reversed without a credit note"))
                .anySatisfy(f -> assertThat(f).startsWith("C9 account:11"));
    }

    private List<String> whenBroken(String sql) {
        return tx.execute(t -> {
            assertThat(jdbc.update(sql)).isEqualTo(1);
            t.setRollbackOnly();
            return findings(LocalDate.parse("2027-01-05")).stream()
                    .map(f -> f.check().name().substring(0, 2) + " " + f.recordRef() + " " + f.message()).toList();
        });
    }
}
