package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Slice 8 step 6: checks C12 to C14. Each test breaks one thing and expects exactly the findings for it. */
class PaymentChecksIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired PaymentService payments;
    @Autowired UsageCorrectionService corrections;
    @Autowired ReconciliationService reconciliation;

    private String pay(long account, String amount) {
        return payments.record(account, new PaymentRequest(new BigDecimal(amount), PaymentMethod.CHEQUE, "CH-" + account,
                LocalDate.parse("2027-01-20"), null), "test").payment().getPaymentNumber();
    }

    /** One invoice of 118.00 and a payment on it. */
    private String paid(long id, int billDay, String amount) {
        subscription(id, billDay, "2026-12-%02d".formatted(billDay), "100.00", null);
        invoice = bill("2027-01-%02d".formatted(billDay - 1));
        return pay(id, amount);
    }

    private String invoice;

    /** Findings of C12 to C14 for one billing account, without its number. */
    private List<String> about(long account, String asOf) {
        ReconciliationScope scope = ReconciliationScope.of(LocalDate.parse(asOf), Instant.now(), ledgerZone);
        return paymentChecks.run(scope).stream().filter(f -> String.valueOf(account).equals(f.billingAccountId()))
                .map(f -> f.check().name().split("_")[0] + " " + f.recordRef() + " " + f.expected().setScale(2) + "/"
                        + f.actual().setScale(2) + " " + f.message()).toList();
    }

    private static String c13(long account, String expected, String actual) {
        return "C13 account:" + account + " " + expected + "/" + actual
                + " Balance of 1100 Accounts Receivable is not invoices minus credit notes and payments";
    }

    private void change(String table, String set, String where, Object value) {
        assertThat(jdbc.update("UPDATE " + table + " SET " + set + " WHERE " + where + " = ?", value)).isEqualTo(1);
    }

    private Long journalOf(String payment) {
        return jdbc.queryForObject("SELECT journal_entry_id FROM payment WHERE payment_number = ?", Long.class, payment);
    }

    @Test
    void paymentsCreditNotesAndReversalsAreCleanOnEveryDay() {
        subscription(120, 2, "2026-12-02", "100.00", null);
        call(120, "s120", "90", "2026-12-24");
        bill("2027-01-01");
        String number = pay(120, "200.00");
        bill("2027-02-01");
        corrections.cancel("SW1", "s120", 1, "Wrong call", "test");
        payments.reverse(number, "Returned", "test");
        for (String day : List.of("2027-01-01", "2027-01-19", "2027-01-20", "2027-02-01", "2027-02-19", "2027-02-20")) {
            assertThat(about(120, day)).as(day).isEmpty();
        }
    }

    @Test
    void aPaymentWithoutItsJournalIsFound() {
        String number = paid(121, 3, "118.00");
        change("journal_entries", "idempotency_key = 'gone'", "id", journalOf(number));
        assertThat(about(121, "2027-01-19")).isEmpty();        // not received yet
        assertThat(about(121, "2027-01-20")).containsExactly(
                "C12 journal:" + journalOf(number) + " 0.00/118.00 Payment journal without a payment: PAYMENT:" + number,
                "C12 payment:" + number + " 118.00/0.00 Has no journal");
    }

    @Test
    void anotherAmountIsFound() {
        String number = paid(122, 4, "118.00");
        change("payment", "amount = 181", "payment_number", number);
        assertThat(about(122, "2027-02-20")).containsExactly("C12 payment:" + number + " 181.00/118.00 Journal "
                + journalOf(number) + " has another amount", c13(122, "-63.00", "0.00"));
    }

    @Test
    void aPaymentBookedOnAnotherCustomerIsFound() {
        String number = paid(123, 5, "118.00");
        change("journal_entries", "finance_profile_id = '999'", "id", journalOf(number));
        assertThat(about(123, "2027-02-20")).containsExactly("C12 payment:" + number + " 118.00/118.00 Journal "
                + journalOf(number) + " is on billing account 999", c13(123, "0.00", "118.00"));
        assertThat(about(999, "2027-02-20")).containsExactly(c13(999, "0.00", "-118.00"));
    }

    @Test
    void aReversalWithoutItsJournalIsFound() {
        String number = paid(124, 6, "118.00");
        payments.reverse(number, "Returned", "test");
        change("journal_entries", "reversal_of = NULL, idempotency_key = 'gone too', event_type = 'REVENUE_REVERSAL', finance_profile_id = NULL", "reversal_of", journalOf(number));
        assertThat(about(124, "2027-02-19")).isEmpty();
        assertThat(about(124, "2027-02-20")).containsExactly(
                "C12 payment:" + number + " 118.00/0.00 Reversed but has no reversal journal", c13(124, "118.00", "0.00"));
    }

    @Test
    void aJournalReversedBesideThePaymentIsFound() {
        String number = paid(125, 7, "118.00");
        change("journal_entries", "reversed = true", "id", journalOf(number));
        assertThat(about(125, "2027-02-20")).containsExactly("C12 payment:" + number + " 118.00/118.00 Journal "
                + journalOf(number) + " was reversed but the payment was not");
    }

    @Test
    void anInvoicePaidTwiceIsFound() {
        String number = paid(126, 8, "118.00");
        jdbc.update("INSERT INTO payment_allocation (payment_id, invoice_id, amount, allocated_on) "
                + "SELECT payment_id, invoice_id, 1, allocated_on FROM payment_allocation a JOIN payment p ON p.id = a.payment_id "
                + "WHERE p.finance_profile_id = 126");
        assertThat(about(126, "2027-02-20")).containsExactly(
                "C14 invoice:" + invoice + " 118.00/119.00 Paid more than its total minus credit notes",
                "C14 payment:" + number + " 118.00/119.00 Used for more than its amount");
    }

    @Test
    void aReversedPaymentThatStillPaysIsFound() {
        String number = paid(127, 9, "118.00");
        payments.reverse(number, "Returned", "test");
        assertThat(jdbc.update("DELETE FROM payment_allocation a USING payment p WHERE p.id = a.payment_id "
                + "AND p.finance_profile_id = 127 AND a.amount < 0")).isEqualTo(1);
        assertThat(about(127, "2027-02-20")).containsExactly(
                "C14 payment:" + number + " 0.00/118.00 Used for more than its amount");
    }

    @Test
    void aPaymentUsedForAnotherCustomerIsFound() {
        String number = paid(128, 10, "118.00");
        subscription(129, 11, "2026-12-11", "100.00", null);
        bill("2027-01-10");
        assertThat(jdbc.update("UPDATE payment_allocation SET invoice_id = (SELECT invoice_id FROM invoice WHERE finance_profile_id = 129) "
                + "WHERE invoice_id = (SELECT invoice_id FROM invoice WHERE finance_profile_id = 128)")).isEqualTo(1);
        assertThat(about(128, "2027-02-20")).containsExactly(
                "C14 payment:" + number + " 118.00/118.00 Pays an invoice of another billing account");
    }

    @Test
    void unusedMoneyNextToAnOpenInvoiceIsFoundOnceTheBillRunMustBeOver() {
        paid(130, 12, "100.00");
        jdbc.update("DELETE FROM payment_allocation a USING payment p WHERE p.id = a.payment_id AND p.finance_profile_id = 130");
        assertThat(about(130, "2027-02-20")).isEmpty();
        change("invoice", "created_on = created_on - INTERVAL '1 day'", "invoice_number", invoice);
        assertThat(about(130, "2027-02-20")).containsExactly(
                "C14 account:130 0.00/100.00 Has unused money 100.00 next to open invoices of 118.00");
    }

    @Test
    void aFindingIsSavedWithTheRun() {
        String number = paid(131, 13, "118.00");
        change("payment", "journal_entry_id = 0", "payment_number", number);
        ReconciliationRunEntity run = reconciliation.run(LocalDate.parse("2027-01-20"));
        assertThat(jdbc.queryForObject("SELECT message FROM reconciliation_finding WHERE run_id = ? AND check_code = 'C12_PAYMENT_JOURNAL' "
                + "AND record_ref = 'payment:' || ?", String.class, run.getId(), number)).startsWith("Points to journal 0 instead of ");
    }
}
