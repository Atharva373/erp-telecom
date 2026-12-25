package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.PaymentEntity;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.receivables.ReceivablesService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 8 step 5: the bank returns a cheque. */
@AutoConfigureMockMvc
@WithMockUser(username = "clerk", roles = "FINANCE")
class PaymentReversalIntegrationTest extends FeeTestBase {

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
        return payments.record(account, new PaymentRequest(new BigDecimal(amount), PaymentMethod.CHEQUE, reference,
                LocalDate.parse("2027-01-20"), null), "test").payment();
    }

    private ResultActions reverse(String paymentNumber, String body) throws Exception {
        return mvc.perform(post("/payments/" + paymentNumber + "/reverse").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static final String RETURNED = "{\"reason\": \"Returned by the bank\"}";

    private String owes(long account) {
        ReceivablesService.Balance balance = receivables.balance(account);
        return balance.owes().setScale(2) + ", unused " + balance.unusedMoney().setScale(2);
    }

    private List<String> journals(long account) {
        return jdbc.queryForList("""
                SELECT j.posting_date::date || ' ' || l.account_code || ' ' || l.entry_type || ' ' || l.amount
                FROM journal_entries j JOIN journal_entry_lines l ON l.journal_entry_id = j.id
                WHERE j.finance_profile_id = ? AND j.event_type = 'PAYMENT_RECEIVED_POSTPAID'
                ORDER BY j.id, l.sort_order""", String.class, String.valueOf(account));
    }

    @Test
    void aReturnedChequeOpensEveryInvoiceAgain() throws Exception {
        subscription(100, 5, "2026-12-05", "100.00", null);
        bill("2027-01-04");
        bill("2027-02-04");
        String number = pay(100, "200.00", "CH-100").getPaymentNumber();
        assertThat(owes(100)).isEqualTo("36.00, unused 0.00");

        reverse(number, RETURNED).andExpect(status().isOk())
                .andExpect(jsonPath("$.reversed").value(true)).andExpect(jsonPath("$.reversedBy").value("clerk"))
                .andExpect(jsonPath("$.reversalReason").value("Returned by the bank"))
                .andExpect(jsonPath("$.amount").value(200.0))
                .andExpect(jsonPath("$.pays").isEmpty()).andExpect(jsonPath("$.unused").value(0.0));
        assertThat(owes(100)).isEqualTo("236.00, unused 0.00");
        assertThat(journals(100)).containsExactly("2027-01-20 1010 DEBIT 200.00", "2027-01-20 1100 CREDIT 200.00",
                "2027-02-20 1010 CREDIT 200.00", "2027-02-20 1100 DEBIT 200.00");

        reverse(number, RETURNED).andExpect(status().isOk());       // sent twice
        assertThat(journals(100)).hasSize(4);

        // The customer hands in the same cheque again
        assertThat(pay(100, "200.00", "CH-100").getPaymentNumber()).isNotEqualTo(number);
        assertThat(owes(100)).isEqualTo("36.00, unused 0.00");
    }

    @Test
    void unusedMoneyTakesThePlaceOfTheReversedPayment() throws Exception {
        subscription(101, 7, "2026-12-07", "100.00", null);
        bill("2027-01-06");
        String first = pay(101, "118.00", "CH-101a").getPaymentNumber();
        pay(101, "100.00", "CH-101b");
        assertThat(owes(101)).isEqualTo("-100.00, unused 100.00");
        reverse(first, RETURNED).andExpect(status().isOk());
        assertThat(owes(101)).isEqualTo("18.00, unused 0.00");
    }

    @Test
    void twoReversalsAtTheSameMomentMakeOneJournal() {
        subscription(102, 9, "2026-12-09", "100.00", null);
        bill("2027-01-08");
        String number = pay(102, "118.00", "CH-102").getPaymentNumber();
        List.of(1, 2).stream().map(n -> CompletableFuture.runAsync(() -> payments.reverse(number, "Returned", "test")))
                .toList().forEach(CompletableFuture::join);
        assertThat(journals(102)).hasSize(4);
        assertThat(owes(102)).isEqualTo("118.00, unused 0.00");
    }

    @Test
    void whenNothingCanBePostedTodayThePaymentStays() throws Exception {
        subscription(103, 11, "2026-12-11", "100.00", null);
        bill("2027-01-10");
        String number = pay(103, "118.00", "CH-103").getPaymentNumber();
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = 3");
        try {
            reverse(number, RETURNED).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(containsString("cannot be reversed today")));
        } finally {
            jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 3");
        }
        assertThat(owes(103)).isEqualTo("0.00, unused 0.00");
        assertThat(payments.get(number).isReversed()).isFalse();
    }

    @Test
    void aReasonIsNeededAndThePaymentMustExist() throws Exception {
        reverse("PAY-NONE", "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.reason").exists());
        reverse("PAY-NONE", RETURNED).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "AGENT")
    void anAgentCannotReverse() throws Exception {
        reverse("PAY-NONE", RETURNED).andExpect(status().isForbidden());
    }
}
