package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.PaymentEntity;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.receivables.ReceivablesService;
import com.atharva.erp_telecom.receivables.ReceivablesService.Balance;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 8 step 3: money goes to the oldest open invoice, and everybody can see what is left to pay. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "photon.dev.endpoints.enabled=true")
class PaymentMatchingIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired PaymentService payments;
    @Autowired ReceivablesService receivables;

    private PaymentEntity pay(long account, String amount, String reference) {
        return payments.record(account, new PaymentRequest(new BigDecimal(amount), PaymentMethod.UPI, reference,
                LocalDate.parse("2027-01-20"), null), "test").payment();
    }

    /** "open of total" of every open invoice, the oldest due date first. */
    private List<String> open(long account) {
        return receivables.balance(account).openInvoices().stream().map(i -> i.open() + " of " + i.total()).toList();
    }

    @Test
    @WithMockUser(roles = "AGENT")
    void aPartPaymentLeavesTheRestOpen() throws Exception {
        subscription(80, 5, "2026-12-05", "100.00", null);
        String invoice = bill("2027-01-04");
        pay(80, "50.00", "M-80");
        mvc.perform(get("/billing-accounts/80/balance")).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value("AR-80"))
                .andExpect(jsonPath("$.owes").value(68.0)).andExpect(jsonPath("$.overdue").value(68.0))
                .andExpect(jsonPath("$.unusedMoney").value(0.0))
                .andExpect(jsonPath("$.openInvoices[0].invoiceNumber").value(invoice))
                .andExpect(jsonPath("$.openInvoices[0].dueDate").value("2027-01-19"))
                .andExpect(jsonPath("$.openInvoices[0].paid").value(50.0))
                .andExpect(jsonPath("$.openInvoices[0].open").value(68.0))
                .andExpect(jsonPath("$.openInvoices[0].daysLate").value(32));
        mvc.perform(get("/billing-accounts/999999/balance")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void onePaymentCanPayTwoInvoicesTheOldestFirst() throws Exception {
        subscription(81, 7, "2026-12-07", "100.00", null);
        String first = bill("2027-01-06");
        String second = bill("2027-02-06");
        PaymentEntity payment = pay(81, "150.00", "M-81");
        assertThat(open(81)).containsExactly("86.00 of 118.00");
        mvc.perform(get("/payments/" + payment.getPaymentNumber())).andExpect(status().isOk())
                .andExpect(jsonPath("$.pays[0].invoiceNumber").value(first)).andExpect(jsonPath("$.pays[0].amount").value(118.0))
                .andExpect(jsonPath("$.pays[1].invoiceNumber").value(second)).andExpect(jsonPath("$.pays[1].amount").value(32.0))
                .andExpect(jsonPath("$.unused").value(0.0));
        mvc.perform(get("/dev/billing/invoices/" + second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.paid").value(32.0)).andExpect(jsonPath("$.open").value(86.0));
    }

    @Test
    void theNextBillRunUsesMoneyThatWasLeft() {
        subscription(82, 9, "2026-12-09", "100.00", null);
        bill("2027-01-08");
        pay(82, "200.00", "M-82");
        Balance before = receivables.balance(82L);
        assertThat(before.owes()).isEqualByComparingTo("-82.00");
        assertThat(before.unusedMoney()).isEqualByComparingTo("82.00");
        assertThat(before.openInvoices()).isEmpty();

        bill("2027-02-08");
        assertThat(open(82)).containsExactly("36.00 of 118.00");
        assertThat(receivables.balance(82L).unusedMoney()).isEqualByComparingTo("0");
    }

    @Test
    void moreThanAThousandWithoutAnInvoiceIsRefused() {
        subscription(83, 11, "2026-12-11", "100.00", null);
        bill("2027-01-10");
        assertThatThrownBy(() -> pay(83, "1500.00", "M-83")).isInstanceOf(ConflictException.class)
                .hasMessageContaining("would leave 1382.00 without an invoice")
                .hasMessageEndingWith("The most that can be recorded now is 1118.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE finance_profile_id = 83", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE finance_profile_id = '83' "
                + "AND event_type = 'PAYMENT_RECEIVED_POSTPAID'", Long.class)).isZero();

        pay(83, "1118.00", "M-83");
        assertThatThrownBy(() -> pay(83, "0.01", "M-83b")).isInstanceOf(ConflictException.class)
                .hasMessageEndingWith("recorded now is 0.00");
    }

    @Test
    void twoPaymentsAtTheSameMomentDoNotPayTheSameInvoiceTwice() {
        subscription(84, 13, "2026-12-13", "100.00", null);
        bill("2027-01-12");
        CyclicBarrier start = new CyclicBarrier(2);
        List<CompletableFuture<PaymentEntity>> both = List.of("M-84a", "M-84b").stream()
                .map(reference -> CompletableFuture.supplyAsync(() -> {
                    try {
                        start.await();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    return pay(84, "100.00", reference);
                })).toList();
        both.forEach(CompletableFuture::join);
        assertThat(open(84)).isEmpty();
        assertThat(receivables.balance(84L).unusedMoney()).isEqualByComparingTo("82.00");
        assertThat(jdbc.queryForObject("SELECT SUM(a.amount) FROM payment_allocation a JOIN payment p ON p.id = a.payment_id "
                + "WHERE p.finance_profile_id = 84", BigDecimal.class)).isEqualByComparingTo("118.00");
    }

    @Test
    void anInvoiceThatIsNotInTheLedgerWaitsAndACrashIsCaughtUp() {
        subscription(85, 16, "2026-12-16", "100.00", null);
        String invoice = bill("2027-01-15");
        jdbc.update("UPDATE invoice SET status = 'ISSUED' WHERE invoice_number = ?", invoice);
        pay(85, "118.00", "M-85");
        assertThat(receivables.balance(85L).unusedMoney()).isEqualByComparingTo("118.00");

        // The next run confirms the journal, on any day, and then uses the money.
        assertThat(billRun.run(LocalDate.parse("2027-01-20")).resumed()).isEqualTo(1);
        assertThat(receivables.balance(85L).owes()).isEqualByComparingTo("0");
        assertThat(receivables.balance(85L).unusedMoney()).isEqualByComparingTo("0");
    }

    @Test
    @WithMockUser(roles = "USER")
    void aPlainUserSeesNothing() throws Exception {
        mvc.perform(get("/billing-accounts/11/balance")).andExpect(status().isForbidden());
    }
}
