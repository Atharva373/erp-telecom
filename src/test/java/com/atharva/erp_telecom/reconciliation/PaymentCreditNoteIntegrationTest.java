package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.receivables.ReceivablesService;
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

/** Slice 8 step 4: a credit note on an invoice that is paid sets money free for another one. */
class PaymentCreditNoteIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired PaymentService payments;
    @Autowired ReceivablesService receivables;
    @Autowired UsageCorrectionService corrections;

    private void pay(long account, String amount) {
        payments.record(account, new PaymentRequest(new BigDecimal(amount), PaymentMethod.CHEQUE, "C-" + account,
                LocalDate.parse("2027-01-20"), null), "test");
    }

    private String open(long account) {
        ReceivablesService.Balance balance = receivables.balance(account);
        return balance.openInvoices().stream().map(i -> i.open() + " of " + i.total()).toList() + " unused "
                + balance.unusedMoney().setScale(2) + " owes " + balance.owes().setScale(2);
    }

    /** First invoice: monthly fee 100.00 and a call of 9.00, with GST 128.62. */
    private void invoiceWithACall(long id, int billDay) {
        subscription(id, billDay, "2026-12-%02d".formatted(billDay), "100.00", null);
        call(id, "s" + id, "90", "2026-12-24");
        bill("2027-01-%02d".formatted(billDay - 1));
    }

    @Test
    void moneyMovesFromThePaidInvoiceToTheOpenOne() {
        invoiceWithACall(90, 5);
        bill("2027-02-04");
        pay(90, "200.00");
        assertThat(open(90)).isEqualTo("[46.62 of 118.00] unused 0.00 owes 46.62");

        corrections.cancel("SW1", "s90", 1, "Wrong call", "test");     // credits 9.00 + 1.62
        assertThat(open(90)).isEqualTo("[36.00 of 118.00] unused 0.00 owes 36.00");
        assertThat(jdbc.queryForList("SELECT a.amount::text FROM payment_allocation a JOIN payment p ON p.id = a.payment_id "
                + "WHERE p.finance_profile_id = 90 ORDER BY a.id", String.class))
                .startsWith("128.62", "71.38").hasSize(4).contains("-10.62", "10.62");
    }

    @Test
    void withoutAnotherInvoiceTheMoneyStaysOnTheAccount() {
        invoiceWithACall(91, 7);
        pay(91, "128.62");
        corrections.cancel("SW1", "s91", 1, "Wrong call", "test");
        assertThat(open(91)).isEqualTo("[] unused 10.62 owes -10.62");
    }

    @Test
    void aCreditNoteOnAnUnpaidInvoiceOnlyLowersIt() {
        invoiceWithACall(92, 9);
        corrections.cancel("SW1", "s92", 1, "Wrong call", "test");
        assertThat(open(92)).isEqualTo("[118.00 of 128.62] unused 0.00 owes 118.00");
    }

    @Test
    void aPaymentWaitsForACreditNote() throws Exception {
        invoiceWithACall(93, 11);
        Object result = whileOpen(() -> corrections.cancel("SW1", "s93", 1, "Wrong call", "test"), () -> {
            pay(93, "128.62");
            return "paid";
        });
        assertThat(result).isEqualTo("paid");
        assertThat(open(93)).isEqualTo("[] unused 10.62 owes -10.62");
    }

    @Test
    void aCreditNoteWaitsForAPayment() throws Exception {
        invoiceWithACall(94, 13);
        Object result = whileOpen(() -> pay(94, "128.62"),
                () -> corrections.cancel("SW1", "s94", 1, "Wrong call", "test").creditNoteNumber());
        assertThat(result.toString()).startsWith("MHC-");
        assertThat(open(94)).isEqualTo("[] unused 10.62 owes -10.62");
    }

    @Test
    void twoCreditNotesAndAPaymentAtTheSameMomentAllGoThrough() {
        subscription(95, 16, "2026-12-16", "100.00", null);
        call(95, "s95a", "90", "2026-12-24");
        call(95, "s95b", "90", "2026-12-25");
        bill("2027-01-15");
        List<Runnable> all = List.of(() -> corrections.cancel("SW1", "s95a", 1, "Wrong call", "test"),
                () -> corrections.cancel("SW1", "s95b", 1, "Wrong call", "test"), () -> pay(95, "139.24"));
        all.stream().map(java.util.concurrent.CompletableFuture::runAsync).toList()
                .forEach(java.util.concurrent.CompletableFuture::join);
        assertThat(open(95)).isEqualTo("[] unused 21.24 owes -21.24");
    }
}
