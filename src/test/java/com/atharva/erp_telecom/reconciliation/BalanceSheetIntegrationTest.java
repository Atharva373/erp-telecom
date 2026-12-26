package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.AgeingService;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.reports.BalanceSheetService;
import com.atharva.erp_telecom.reports.ProfitAndLossService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 9 step 5: one customer who owes 118.00, one who has paid 82.00 too much, capital and rent. */
@AutoConfigureMockMvc
class BalanceSheetIntegrationTest extends ReportTestBase {

    @Autowired MockMvc mvc;
    @Autowired BalanceSheetService service;
    @Autowired ProfitAndLossService profitAndLoss;
    @Autowired PaymentService payments;
    @Autowired AgeingService ageing;

    @BeforeAll
    void twoCustomersCapitalAndRent() {
        subscription(180, 5, "2026-12-05", "100.00", null);
        subscription(181, 7, "2026-12-07", "100.00", null);
        bill("2027-01-04");
        bill("2027-01-06");
        payments.record(181L, new PaymentRequest(new BigDecimal("200.00"), PaymentMethod.UPI, "U-181",
                LocalDate.parse("2027-01-10"), null), "test");
        book("2026-03-15", "1010", "3000", "1000.00");
        book("2026-03-31", "5100", "1010", "300.00");
        book("2027-01-15", "5100", "1010", "250.00");
    }

    private BalanceSheetService.BalanceSheet on(String day) {
        return service.balanceSheet("PHOTON_MH", LocalDate.parse(day));
    }

    private static List<String> shown(List<BalanceSheetService.Row> rows) {
        return rows.stream().map(r -> r.name() + " " + r.amount().setScale(2)).toList();
    }

    @Test
    void whoOwesAndWhoHasPaidTooMuchAreShownApart() {
        BalanceSheetService.BalanceSheet sheet = on("2027-01-31");
        assertThat(shown(sheet.assets())).containsExactly("Bank 650.00", "Customers owe 139.83", "Unbilled Receivables 0.01");
        assertThat(shown(sheet.liabilities())).containsExactly("Customers' unused money 82.00", "CGST Output 1.67",
                "SGST Output 1.66", "IGST Output 36.00");
        assertThat(shown(sheet.equity())).containsExactly("Owner's Capital 1000.00", "Result of earlier years -300.00",
                "Result of this year since 2026-04-01 -31.49");
        assertThat(sheet.totalAssets()).isEqualByComparingTo("789.84");
        assertThat(sheet.totalLiabilitiesAndEquity()).isEqualByComparingTo("789.84");
    }

    @Test
    void onTheFirstOfAprilTheYearStartsAgainWithoutAJournal() {
        assertThat(shown(on("2026-03-31").equity())).containsExactly("Owner's Capital 1000.00", "Result of this year since 2025-04-01 -300.00");
        assertThat(shown(on("2026-04-01").equity())).containsExactly("Owner's Capital 1000.00", "Result of earlier years -300.00",
                "Result of this year since 2026-04-01 0.00");
        assertThat(shown(on("2027-04-01").equity())).containsExactly("Owner's Capital 1000.00", "Result of earlier years -331.49",
                "Result of this year since 2027-04-01 0.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-03-14", "2026-03-31", "2026-12-31", "2027-01-04", "2027-01-10", "2027-01-15", "2027-02-20", "2027-04-01"})
    void bothSidesAreEqualOnEveryDay(String day) {
        BalanceSheetService.BalanceSheet sheet = on(day);
        assertThat(sheet.balanced()).isTrue();
        BigDecimal thisYear = sheet.equity().get(sheet.equity().size() - 1).amount();
        assertThat(thisYear).isEqualByComparingTo(profitAndLoss.profitAndLoss("PHOTON_MH", null, LocalDate.parse(day)).result());
    }

    @Test
    void customersAreTheSameAsInTheListOfWhoOwesMoney() {
        AgeingService.Total total = ageing.ageing(LocalDate.parse("2027-02-20")).totals().get(0);
        BalanceSheetService.BalanceSheet sheet = on("2027-02-20");
        assertThat(sheet.liabilities().get(0).amount()).isEqualByComparingTo(total.unusedMoney());
        assertThat(sheet.assets().get(1).amount()).isEqualByComparingTo(total.owes().add(total.unusedMoney()));
    }

    @Test
    @WithMockUser(roles = "AUDITOR")
    void anAuditorSeesIt() throws Exception {
        mvc.perform(get("/reports/balance-sheet").param("companyCode", "PHOTON_MH")).andExpect(status().isOk())
                .andExpect(jsonPath("$.header.to").value("2027-02-20")).andExpect(jsonPath("$.balanced").value(true))
                .andExpect(jsonPath("$.assets[1].accountCode").value("1100"))
                .andExpect(jsonPath("$.liabilities[0].accountCode").value("1100"));
    }
}
