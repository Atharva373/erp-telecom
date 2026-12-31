package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import com.atharva.erp_telecom.receivables.PaymentRequest;
import com.atharva.erp_telecom.receivables.PaymentService;
import com.atharva.erp_telecom.reports.AccountLedgerService;
import com.atharva.erp_telecom.reports.TrialBalanceService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 9 step 3: the lines of an account add up to its balance in the trial balance. */
@AutoConfigureMockMvc
@WithMockUser(roles = "AUDITOR")
class AccountLedgerIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired AccountLedgerService service;
    @Autowired TrialBalanceService trialBalance;
    @Autowired PaymentService payments;

    private String invoice;
    private String payment;

    @BeforeAll
    void invoicePaymentAndReversal() {
        subscription(160, 5, "2026-12-05", "100.00", null);
        invoice = bill("2027-01-04");
        payment = payments.record(160L, new PaymentRequest(new BigDecimal("118.00"), PaymentMethod.CHEQUE, "CH-160",
                LocalDate.parse("2027-01-20"), null), "test").payment().getPaymentNumber();
        payments.reverse(payment, "Returned", "test");
    }

    private AccountLedgerService.AccountLedger ledger(String account, String from, String to, int page, int size) {
        return service.ledger("PHOTON_MH", account, LocalDate.parse(from), LocalDate.parse(to), page, size);
    }

    private static String shown(AccountLedgerService.Line l) {
        return l.date() + " " + l.debit().setScale(2) + " " + l.credit().setScale(2) + " = " + l.balance().setScale(2);
    }

    @Test
    void everyLineShowsTheBalanceAfterIt() {
        AccountLedgerService.AccountLedger report = ledger("1100", "2027-01-01", "2027-02-28", 0, 100);
        assertThat(report.openingBalance()).isEqualByComparingTo("21.83");
        assertThat(report.lines().stream().map(AccountLedgerIntegrationTest::shown)).containsExactly(
                "2027-01-04 118.00 0.00 = 139.83", "2027-01-20 0.00 118.00 = 21.83", "2027-02-20 118.00 0.00 = 139.83");
        assertThat(report.closingBalance()).isEqualByComparingTo("139.83");
        assertThat(report.totalDebit()).isEqualByComparingTo("236.00");
        assertThat(report.totalCredit()).isEqualByComparingTo("118.00");

        AccountLedgerService.Line paid = report.lines().get(1);
        AccountLedgerService.Line returned = report.lines().get(2);
        assertThat(report.lines().get(0).source()).contains(invoice);
        assertThat(paid.source()).contains(payment);
        assertThat(paid.billingAccountId()).isEqualTo("160");
        assertThat(paid.reversed()).isTrue();
        assertThat(returned.reversalOf()).isEqualTo(paid.journalId());
    }

    @Test
    void aRevenueAccountGrowsWithItsCredits() {
        AccountLedgerService.AccountLedger report = ledger("4100", "2026-12-01", "2026-12-31", 0, 100);
        assertThat(report.lines().stream().map(AccountLedgerIntegrationTest::shown)).containsExactly(
                "2026-12-10 0.00 12.50 = 12.50", "2026-12-10 0.00 6.00 = 18.50", "2026-12-10 0.00 0.01 = 18.51");
        assertThat(report.closingBalance()).isEqualByComparingTo("18.51");
    }

    @Test
    void pagesTogetherAreTheWholeLedger() {
        List<AccountLedgerService.Line> all = ledger("1100", "2026-04-01", "2027-02-28", 0, 100).lines();
        List<AccountLedgerService.Line> pages = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            AccountLedgerService.AccountLedger report = ledger("1100", "2026-04-01", "2027-02-28", page, 3);
            assertThat(report.totalLines()).isEqualTo(4);
            assertThat(report.closingBalance()).isEqualByComparingTo("139.83");
            pages.addAll(report.lines());
        }
        assertThat(pages).hasSize(4).isEqualTo(all);
    }

    @Test
    void everyAccountEndsWithItsBalanceInTheTrialBalance() {
        List<TrialBalanceService.Row> rows = trialBalance.trialBalance("PHOTON_MH", LocalDate.parse("2027-02-28")).accounts();
        assertThat(rows).hasSizeGreaterThan(4);
        for (TrialBalanceService.Row row : rows) {
            assertThat(ledger(row.accountCode(), "2027-01-15", "2027-02-28", 0, 1).closingBalance()).as(row.accountCode())
                    .isEqualByComparingTo(row.debit().add(row.credit()));
        }
    }

    @Test
    void withoutDaysItIsTheFinancialYearUntilToday() throws Exception {
        mvc.perform(get("/reports/accounts/1010").param("companyCode", "PHOTON_MH")).andExpect(status().isOk())
                .andExpect(jsonPath("$.header.from").value("2026-04-01")).andExpect(jsonPath("$.header.to").value("2027-02-20"))
                .andExpect(jsonPath("$.accountName").value("Bank")).andExpect(jsonPath("$.lines.length()").value(2))
                .andExpect(jsonPath("$.lines[0].event").value("PAYMENT_RECEIVED_POSTPAID"))
                .andExpect(jsonPath("$.closingBalance").value(0.0));
    }

    @Test
    void wrongRequestsAreRefused() throws Exception {
        mvc.perform(get("/reports/accounts/9999").param("companyCode", "PHOTON_MH")).andExpect(status().isNotFound());
        mvc.perform(get("/reports/accounts/1010").param("companyCode", "PHOTON_MH").param("size", "1001")).andExpect(status().isBadRequest());
        mvc.perform(get("/reports/accounts/1010").param("companyCode", "PHOTON_MH").param("from", "2027-02-02").param("to", "2027-02-01"))
                .andExpect(status().isBadRequest());
    }
}
