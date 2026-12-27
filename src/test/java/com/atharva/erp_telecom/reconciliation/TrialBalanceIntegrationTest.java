package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.reports.TrialBalanceService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 9 step 2: the trial balance of the clean books, and of one more invoice in January. */
@AutoConfigureMockMvc
class TrialBalanceIntegrationTest extends FeeTestBase {

    @Autowired MockMvc mvc;
    @Autowired TrialBalanceService service;

    @BeforeAll
    void oneSubscriptionWithFees() {
        subscription(150, 5, "2026-12-31", "100.00", "50.00");
        bill("2027-01-04");
    }

    private List<String> on(String day) {
        TrialBalanceService.TrialBalance report = service.trialBalance("PHOTON_MH", LocalDate.parse(day));
        assertThat(report.balanced()).isTrue();
        return report.accounts().stream().map(r -> r.accountCode() + " " + r.debit().setScale(2) + " " + r.credit().setScale(2)).toList();
    }

    @Test
    void everyAccountHasItsBalanceOnThatDay() {
        assertThat(on("2026-12-09")).isEmpty();
        // Two calls of 18.50 on the invoice of 31 December, and one of 0.01 that came after it
        assertThat(on("2026-12-30")).containsExactly("1150 18.51 0.00", "4100 0.00 18.51");
        List<String> december = List.of("1100 21.83 0.00", "1150 53.24 0.00", "2210 0.00 1.67", "2220 0.00 1.66",
                "4100 0.00 18.51", "4200 0.00 3.23", "4300 0.00 50.00");   // the first of 31 days is earned
        assertThat(on("2026-12-31")).isEqualTo(december);
        assertThat(on("2027-01-03")).isEqualTo(december);
        assertThat(on("2027-01-04")).containsExactly("1100 99.86 0.00", "1150 0.01 0.00", "2210 0.00 1.67", "2220 0.00 1.66",
                "2230 0.00 11.90", "4100 0.00 18.51", "4200 0.00 16.13", "4300 0.00 50.00");
    }

    @Test
    @WithMockUser(roles = "AUDITOR")
    void aReportSaysWhetherItCanStillChange() throws Exception {
        mvc.perform(get("/reports/trial-balance").param("companyCode", "PHOTON_MH").param("asOf", "2026-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.header.companyName").value("Photon Networks LLP - Maharashtra"))
                .andExpect(jsonPath("$.header.currencyCode").value("INR"))
                .andExpect(jsonPath("$.header.status").value("PROVISIONAL"))
                .andExpect(jsonPath("$.header.openPeriods[0]").value("2026-12"))
                .andExpect(jsonPath("$.accounts[0].accountName").value("Accounts Receivable"))
                .andExpect(jsonPath("$.totalDebit").value(75.07)).andExpect(jsonPath("$.totalCredit").value(75.07));
        // Closed is not enough, because it can be opened again
        for (String status : List.of("CLOSED", "LOCKED")) {
            jdbc.update("UPDATE posting_periods SET status = ? WHERE id = 1", status);
            assertThat(service.trialBalance("PHOTON_MH", YEAR_END).header().status().name())
                    .isEqualTo(status.equals("LOCKED") ? "FINAL" : "PROVISIONAL");
        }
        assertThat(service.trialBalance("PHOTON_MH", LocalDate.parse("2027-01-01")).header().openPeriods()).containsExactly("2027-1");
        // No posting period at all: nobody has closed that month
        assertThat(service.trialBalance("PHOTON_MH", LocalDate.parse("2026-11-30")).header().status().name()).isEqualTo("PROVISIONAL");
        jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 1");
    }

    @Test
    void otherCompaniesAndCurrenciesStayOut() {
        jdbc.update("INSERT INTO companies (company_id, company_code, company_name, state_code, currency_code, parent, created_on, updated_on) "
                + "VALUES (2, 'PHOTON_GJ', 'Photon Gujarat', '24', 'INR', false, NOW(), NOW())");
        assertThat(service.trialBalance("PHOTON_GJ", YEAR_END).accounts()).isEmpty();
        Long journal = jdbc.queryForObject("SELECT MIN(id) FROM journal_entries", Long.class);
        jdbc.update("UPDATE journal_entries SET currency_code = 'USD' WHERE id = ?", journal);
        TrialBalanceService.TrialBalance report = service.trialBalance("PHOTON_MH", LocalDate.parse("2026-12-30"));
        jdbc.update("UPDATE journal_entries SET currency_code = 'INR' WHERE id = ?", journal);
        assertThat(report.header().journalsInOtherCurrencies()).isEqualTo(1);
        assertThat(report.totalDebit()).isEqualByComparingTo("6.01");
    }

    @Test
    void aBrokenJournalShowsAsTwoDifferentTotals() {
        Long line = jdbc.queryForObject("SELECT MIN(id) FROM journal_entry_lines", Long.class);
        jdbc.update("UPDATE journal_entry_lines SET amount = amount + 1 WHERE id = ?", line);
        TrialBalanceService.TrialBalance report = service.trialBalance("PHOTON_MH", YEAR_END);
        jdbc.update("UPDATE journal_entry_lines SET amount = amount - 1 WHERE id = ?", line);
        assertThat(report.balanced()).isFalse();
    }

    @Test
    @WithMockUser(roles = "FINANCE")
    void anUnknownCompanyIsNotFound() throws Exception {
        mvc.perform(get("/reports/trial-balance").param("companyCode", "NOBODY")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "AGENT")
    void anAgentDoesNotSeeReports() throws Exception {
        mvc.perform(get("/reports/trial-balance").param("companyCode", "PHOTON_MH")).andExpect(status().isForbidden());
    }
}
