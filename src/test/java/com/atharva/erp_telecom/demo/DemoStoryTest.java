package com.atharva.erp_telecom.demo;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What a visitor of the demo finds. The subclasses start it on days on which counting back in months goes wrong easily. */
abstract class DemoStoryTest extends DemoIntegrationTestBase {

    @Autowired Clock ledgerClock;

    private String amounts(String subscriberId) {
        return String.join(", ", jdbc.queryForList("""
                SELECT i.total_amount FROM invoice i WHERE i.finance_profile_id =
                (SELECT finance_profile_id FROM contracts WHERE subscriber_id = ?) ORDER BY i.cycle_end""",
                String.class, subscriberId));
    }

    @Test
    void ashasInvoicesAreTheOnesInTheReadme() {
        // 499 + 100 once + 114.90 usage, and 499 + 114.90, both plus 18% GST.
        assertThat(amounts(DemoStory.ASHA)).isEqualTo("842.40, 724.40");
        assertThat(count("invoice")).isEqualTo(4);
        assertThat(count("invoice WHERE journal_entry_id IS NULL")).isZero();
    }

    @Test
    void theReconciliationIsBalancedAndCoversTheWholeStory() throws Exception {
        LocalDate today = LocalDate.now(ledgerClock);
        mvc.perform(post("/dev/reconciliation/runs").param("asOf", today.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BALANCED"))
                .andExpect(jsonPath("$.usageCount").value(16))
                .andExpect(jsonPath("$.invoiceCount").value(4));
    }

    @Test
    void ashaOwesOnlyHerSecondInvoiceAndTheCompanyIsOverdue() throws Exception {
        LocalDate today = LocalDate.now(ledgerClock);
        String answer = mvc.perform(get("/receivables").param("asOf", today.toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer("finance")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[1].customer").value("Asha Rao"))
                .andExpect(jsonPath("$.accounts[1].owes").value(724.40))
                .andReturn().getResponse().getContentAsString();
        assertThat(LocalDate.parse(JsonPath.read(answer, "$.accounts[0].oldestDueDate"))).isBefore(today);
    }

    @Test
    void theBankAccountHasCapitalAndPaymentsMinusTwoRents() {
        assertThat(jdbc.queryForObject("""
                SELECT SUM(CASE entry_type WHEN 'DEBIT' THEN amount ELSE -amount END)
                FROM journal_entry_lines WHERE account_code = '1010'""", BigDecimal.class))
                .isEqualByComparingTo("81842.40");
    }

    @Test
    void todaysUsageWaitsForTheNextInvoice() {
        assertThat(jdbc.queryForList("SELECT amount FROM mediated_usage WHERE status = 'POSTED' ORDER BY amount",
                BigDecimal.class)).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("1.80"), new BigDecimal("12.80"));
    }
}
