package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.AgeingService;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice 8 step 7: the list of who owes money. Three customers, two of whom have paid something, next to billing
 * account 11 of the test base, which has an invoice of 21.83 due on 15 January.
 */
@AutoConfigureMockMvc
class ReceivablesIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired AgeingService ageing;
    @Autowired PaymentService payments;

    @BeforeAll
    void threeCustomers() {
        subscription(140, 5, "2026-12-05", "100.00", null);
        subscription(141, 7, "2026-12-07", "100.00", null);
        subscription(142, 9, "2026-12-09", "100.00", null);
        bill("2027-01-04");         // due on 19 January
        bill("2027-02-04");
        bill("2027-01-06");
        bill("2027-01-08");
        pay(141, "18.00", "2027-01-15");
        String returned = pay(142, "118.00", "2027-01-20");
        pay(142, "200.00", "2027-01-25");
        payments.reverse(returned, "Returned", "test");
    }

    private String pay(long account, String amount, String day) {
        return payments.record(account, new PaymentRequest(new BigDecimal(amount), PaymentMethod.UPI, account + day,
                LocalDate.parse(day), null), "test").payment().getPaymentNumber();
    }

    private AgeingService.Account of(long account, String asOf) {
        return ageing.ageing(LocalDate.parse(asOf)).accounts().stream().filter(a -> a.billingAccountId() == account)
                .findFirst().orElseThrow();
    }

    private static String shown(BigDecimal... amounts) {
        return List.of(amounts).stream().map(a -> a.setScale(0).toPlainString()).toList().toString();
    }

    /** Due on 19 January and 19 February. The second invoice is dated 4 February. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            2027-01-19 | [118, 0, 0, 0, 0]
            2027-01-20 | [0, 118, 0, 0, 0]
            2027-02-03 | [0, 118, 0, 0, 0]
            2027-02-18 | [118, 118, 0, 0, 0]
            2027-02-19 | [118, 0, 118, 0, 0]
            2027-03-20 | [0, 118, 118, 0, 0]
            2027-03-21 | [0, 118, 0, 118, 0]
            2027-04-19 | [0, 0, 118, 118, 0]
            2027-04-20 | [0, 0, 118, 0, 118]""")
    void anInvoiceMovesUpAsItGetsOlder(String asOf, String expected) {
        AgeingService.Late late = of(140, asOf).invoices();
        assertThat(shown(late.notDue(), late.days1To30(), late.days31To60(), late.days61To90(), late.over90())).isEqualTo(expected);
    }

    /** Two different ways to the same number: invoices and payments here, journal lines there. */
    @ParameterizedTest
    @CsvSource({"2027-01-03", "2027-01-04", "2027-01-15", "2027-01-20", "2027-01-25", "2027-02-04", "2027-02-19", "2027-02-20"})
    void theTotalIsTheBalanceOfTheReceivablesAccount(String asOf) {
        BigDecimal ledger = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN l.entry_type = 'DEBIT' THEN l.amount ELSE -l.amount END), 0)
                FROM journal_entry_lines l JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code = '1100' AND j.posting_date < ?::date + 1""", BigDecimal.class, asOf);
        BigDecimal listed = ageing.ageing(LocalDate.parse(asOf)).totals().stream().map(AgeingService.Total::owes)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(listed).isEqualByComparingTo(ledger);
    }

    @Test
    @WithMockUser(roles = "FINANCE")
    void theOldestDebtComesFirstAndTodayIsTheDefault() throws Exception {
        mvc.perform(get("/receivables")).andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value("2027-02-20"))
                .andExpect(jsonPath("$.accounts[*].billingAccountId").value(org.hamcrest.Matchers.contains(11, 140, 141, 142)))
                .andExpect(jsonPath("$.accounts[1].accountNumber").value("AR-140"))
                .andExpect(jsonPath("$.accounts[1].oldestDueDate").value("2027-01-19"))
                .andExpect(jsonPath("$.accounts[2].owes").value(100.0))
                .andExpect(jsonPath("$.accounts[3].owes").value(-82.0))     // has paid too much
                .andExpect(jsonPath("$.accounts[3].unusedMoney").value(82.0))
                .andExpect(jsonPath("$.totals.length()").value(1))
                .andExpect(jsonPath("$.totals[0].currencyCode").value("INR"))
                .andExpect(jsonPath("$.totals[0].owes").value(275.83));
    }

    @Test
    @WithMockUser(roles = "AGENT")
    void anAgentDoesNotSeeTheList() throws Exception {
        mvc.perform(get("/receivables")).andExpect(status().isForbidden());
    }
}
