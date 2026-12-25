package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.jayway.jsonpath.JsonPath;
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
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 8 step 2: a payment is recorded once and posted. Every test has its own billing account that owes 118.00. */
@AutoConfigureMockMvc
@WithMockUser(username = "clerk", roles = "FINANCE")
class PaymentIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired PaymentService payments;

    private void owes118(long account, int billDay) {
        subscription(account, billDay, "2026-12-%02d".formatted(billDay), "100.00", null);
        bill("2027-01-%02d".formatted(billDay - 1));
    }

    private ResultActions pay(long account, String amount, String method, String reference, String receivedOn) throws Exception {
        return mvc.perform(post("/billing-accounts/" + account + "/payments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": %s, \"method\": \"%s\", \"reference\": \"%s\"%s}".formatted(amount, method, reference,
                        receivedOn == null ? "" : ", \"receivedOn\": \"" + receivedOn + "\"")));
    }

    private long count(String reference) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE reference = ?", Long.class, reference);
    }

    private List<String> paymentJournals(long account) {
        return jdbc.queryForList("""
                SELECT j.posting_date::date || ' ' || l.account_code || ' ' || l.entry_type || ' ' || l.amount
                FROM journal_entries j JOIN journal_entry_lines l ON l.journal_entry_id = j.id
                WHERE j.finance_profile_id = ? AND j.event_type = 'PAYMENT_RECEIVED_POSTPAID'
                ORDER BY j.id, l.sort_order""", String.class, String.valueOf(account));
    }

    @Test
    void aPaymentMovesMoneyFromReceivablesToTheBankOnTheDayItArrived() throws Exception {
        owes118(70, 5);
        String body = pay(70, "118.00", "UPI", " upi-70 ", "2027-01-10").andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentNumber").value(containsString("PAY-PHOTON_MH-")))
                .andExpect(jsonPath("$.reference").value("UPI-70"))
                .andExpect(jsonPath("$.currencyCode").value("INR"))
                .andExpect(jsonPath("$.createdBy").value("clerk"))
                .andReturn().getResponse().getContentAsString();
        assertThat(paymentJournals(70)).containsExactly("2027-01-10 1010 DEBIT 118.00", "2027-01-10 1100 CREDIT 118.00");
        mvc.perform(get("/payments/" + JsonPath.read(body, "$.paymentNumber"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(118.0));
        mvc.perform(get("/payments/PAY-NONE")).andExpect(status().isNotFound());
    }

    @Test
    void theSamePaymentSentAgainIsReturnedAndNotBookedAgain() throws Exception {
        owes118(71, 7);
        String first = pay(71, "50", "UPI", "UPI-71", "2027-01-10").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String number = JsonPath.read(first, "$.paymentNumber");
        pay(71, "50.00", "UPI", "upi-71", "2027-01-10").andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentNumber").value(number));
        pay(71, "50.00", "UPI", "UPI-71", null).andExpect(status().isOk());

        pay(71, "51.00", "UPI", "UPI-71", "2027-01-10").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("is already payment " + number)));
        pay(71, "50.00", "UPI", "UPI-71", "2027-01-11").andExpect(status().isConflict());
        pay(11, "50.00", "UPI", "UPI-71", "2027-01-10").andExpect(status().isConflict());
        assertThat(paymentJournals(71)).hasSize(2);

        pay(71, "50.00", "CHEQUE", "UPI-71", "2027-01-10").andExpect(status().isCreated());   // another method, another payment
    }

    @Test
    void theSamePaymentTwiceAtTheSameMomentIsBookedOnce() throws Exception {
        owes118(72, 9);
        List<Object> results = together(72, 72, "UPI-72");
        assertThat(results).allMatch(r -> r instanceof PaymentService.Recorded);
        assertThat(results.stream().filter(r -> ((PaymentService.Recorded) r).created())).hasSize(1);
        assertThat(count("UPI-72")).isEqualTo(1);
        assertThat(paymentJournals(72)).hasSize(2);
    }

    @Test
    void oneReferenceForTwoCustomersAtTheSameMomentIsBookedForOne() throws Exception {
        owes118(73, 11);
        owes118(74, 13);
        List<Object> results = together(73, 74, "UPI-73");
        assertThat(results.stream().filter(r -> r instanceof PaymentService.Recorded)).hasSize(1);
        assertThat(results.stream().filter(r -> r instanceof ConflictException)).hasSize(1);
        assertThat(count("UPI-73")).isEqualTo(1);
        assertThat(paymentJournals(73).size() + paymentJournals(74).size()).isEqualTo(2);
    }

    private List<Object> together(long accountA, long accountB, String reference) {
        CyclicBarrier start = new CyclicBarrier(2);
        List<CompletableFuture<Object>> calls = List.of(accountA, accountB).stream()
                .map(account -> CompletableFuture.<Object>supplyAsync(() -> {
                    try {
                        start.await();
                        return payments.record(account, new PaymentRequest(new BigDecimal("118.00"), PaymentMethod.UPI,
                                reference, null, null), "test");
                    } catch (Exception e) {
                        return e;
                    }
                })).toList();
        return calls.stream().map(CompletableFuture::join).toList();
    }

    @Test
    void wrongRequestsAreRefused() throws Exception {
        for (String amount : List.of("0", "-5", "1.005", "null")) {
            pay(11, amount, "UPI", "UPI-X", null).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors.amount").exists());
        }
        pay(11, "5", "UPI", " ", null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.reference").exists());
        pay(11, "5", "UPI", "UPI-X", "2027-01-21").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("in the future")));
        pay(999999, "5", "UPI", "UPI-X", null).andExpect(status().isNotFound());
        assertThat(count("UPI-X")).isZero();
    }

    @Test
    void aPaymentOfAClosedMonthIsPostedToday() throws Exception {
        owes118(75, 16);
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = 1");
        try {
            pay(75, "10.00", "CASH", "R-75", "2026-12-28").andExpect(status().isCreated())
                    .andExpect(jsonPath("$.receivedOn").value("2026-12-28"));
        } finally {
            jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 1");
        }
        assertThat(paymentJournals(75)).allMatch(line -> line.startsWith("2027-01-20"));
    }

    @Test
    void withoutThePostingRuleNothingIsSaved() throws Exception {
        owes118(76, 18);
        jdbc.update("UPDATE posting_rules SET active = false WHERE id = 4");
        try {
            pay(76, "10.00", "CASH", "R-76", null).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(containsString("cannot be posted")));
        } finally {
            jdbc.update("UPDATE posting_rules SET active = true WHERE id = 4");
        }
        assertThat(count("R-76")).isZero();
        pay(76, "10.00", "CASH", "R-76", null).andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(roles = "AGENT")
    void anAgentCannotRecordPayments() throws Exception {
        pay(11, "5", "UPI", "UPI-Y", null).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE role_name = 'ROLE_FINANCE'", Long.class)).isEqualTo(1);
    }
}
