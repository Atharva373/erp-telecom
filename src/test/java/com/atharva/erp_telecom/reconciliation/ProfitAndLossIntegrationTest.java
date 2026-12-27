package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.reports.ProfitAndLossService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 9 step 4: revenue and expenses between two days. */
@AutoConfigureMockMvc
class ProfitAndLossIntegrationTest extends ReportTestBase {

    @Autowired MockMvc mvc;
    @Autowired ProfitAndLossService service;

    @BeforeAll
    void feesAndRent() {
        subscription(170, 5, "2026-12-05", "100.00", "50.00");
        bill("2027-01-04");
        book("2026-03-31", "5100", "1010", "7.00");        // the year before
        book("2026-04-01", "5100", "1010", "11.00");
        book("2027-01-01", "1010", "3000", "1000.00");     // capital is no revenue
        book("2027-01-31", "5100", "1010", "200.00");
        book("2027-02-01", "5100", "1010", "13.00");
    }

    private ProfitAndLossService.ProfitAndLoss report(String from, String to) {
        return service.profitAndLoss("PHOTON_MH", from == null ? null : LocalDate.parse(from), LocalDate.parse(to));
    }

    private static List<String> shown(List<ProfitAndLossService.Row> rows) {
        return rows.stream().map(r -> r.accountCode() + " " + r.amount().setScale(2)).toList();
    }

    @Test
    void aMonthHasItsFirstAndItsLastDay() {
        ProfitAndLossService.ProfitAndLoss january = report("2027-01-01", "2027-01-31");
        assertThat(shown(january.revenue())).containsExactly("4200 12.90");   // 1 to 4 January, the rest is December
        assertThat(shown(report("2026-12-01", "2026-12-31").revenue())).containsExactly("4100 18.51", "4200 87.10", "4300 50.00");
        assertThat(shown(january.expenses())).containsExactly("5100 200.00");
        assertThat(january.result()).isEqualByComparingTo("-187.10");
    }

    @Test
    void withoutFromItIsTheFinancialYear() {
        ProfitAndLossService.ProfitAndLoss year = report(null, "2027-02-20");
        assertThat(year.header().from()).isEqualTo("2026-04-01");
        assertThat(shown(year.revenue())).containsExactly("4100 18.51", "4200 100.00", "4300 50.00");
        assertThat(shown(year.expenses())).containsExactly("5100 224.00");
        assertThat(year.result()).isEqualByComparingTo("-55.49");
        assertThat(report(null, "2026-03-31").header().from()).isEqualTo("2025-04-01");
        assertThat(report(null, "2026-04-01").header().from()).isEqualTo("2026-04-01");
    }

    @Test
    void theMonthsOfAYearAddUpToTheYear() {
        BigDecimal months = BigDecimal.ZERO;
        for (LocalDate first = LocalDate.parse("2026-04-01"); first.isBefore(LocalDate.parse("2027-04-01")); first = first.plusMonths(1)) {
            months = months.add(service.profitAndLoss("PHOTON_MH", first, first.plusMonths(1).minusDays(1)).result());
        }
        assertThat(months).isEqualByComparingTo(report(null, "2027-03-31").result());
    }

    @Test
    @WithMockUser(roles = "FINANCE")
    void theReportSaysWhatIsMissing() throws Exception {
        mvc.perform(get("/reports/profit-and-loss").param("companyCode", "PHOTON_MH")).andExpect(status().isOk())
                .andExpect(jsonPath("$.header.to").value("2027-02-20"))
                .andExpect(jsonPath("$.totalRevenue").value(168.51)).andExpect(jsonPath("$.totalExpenses").value(224.0))
                .andExpect(jsonPath("$.note").value(containsString("since the last month end")));
        mvc.perform(get("/reports/profit-and-loss").param("companyCode", "PHOTON_MH").param("from", "2027-03-01"))
                .andExpect(status().isBadRequest());
    }
}
