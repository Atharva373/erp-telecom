package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.EarnedFeeService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks C10 and C11 of slice 7, and C16 of slice 10. Each test breaks one thing and expects exactly the finding for it. */
class FeeChecksIntegrationTest extends FeeTestBase {

    @Autowired ReconciliationService reconciliation;
    @Autowired EarnedFeeService earnedFees;

    @BeforeAll
    void earlierMonths() {
        openPeriodsFromMarch();
    }

    /** Findings of the two fee checks about one subscription and its billing account, which have the same id. */
    private List<String> about(long id, String asOf) {
        return findings(asOf).stream().filter(f -> f.startsWith("C10") || f.startsWith("C11"))
                .filter(f -> f.contains("C-" + id) || f.contains("account:" + id + ":")).toList();
    }

    /** The same for C16. */
    private List<String> aboutRevenue(long id, String asOf) {
        return findings(asOf).stream().filter(f -> f.startsWith("C16") && f.contains("C-" + id + ":")).toList();
    }

    private void earn(long account, String upTo) {
        new TransactionTemplate(transactions).executeWithoutResult(tx -> earnedFees.earn(account, LocalDate.parse(upTo)));
    }

    private void breakLine(long subscription, String change) {
        assertThat(jdbc.update("UPDATE invoice_items SET " + change + " WHERE contract_id = ?", subscription)).isEqualTo(1);
    }

    /** Bill days that some months do not have, over a year with a February. */
    @ParameterizedTest
    @ValueSource(ints = {1, 15, 28, 29, 30, 31})
    void whatTheBillRunChargesIsWhatC10Expects(int billDay) {
        long id = 100 + billDay;
        subscription(id, billDay, "2026-03-17", "499.99", "250.00");
        assertThat(about(id, "2026-12-29")).hasSize(2);       // nothing is billed yet
        LocalDate cycleEnd = LocalDate.parse("2027-01-01");
        while (com.atharva.erp_telecom.billing.BillCycle.closingOn(billDay, cycleEnd).isEmpty()) {
            cycleEnd = cycleEnd.plusDays(1);
        }
        assertThat(billRun.run(cycleEnd).failed()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM invoice_items WHERE contract_id = ?", Long.class, id)).isGreaterThan(10);
        assertThat(about(id, cycleEnd.plusDays(2).toString())).isEmpty();
        // The revenue is right at the end of every month, not only at the end
        for (int month = 4; month <= 12; month++) {
            assertThat(aboutRevenue(id, LocalDate.of(2026, month, 2).toString())).as("month before " + month).isEmpty();
        }
        assertThat(aboutRevenue(id, cycleEnd.plusDays(2).toString())).isEmpty();
    }

    @Test
    void aFeeIsMissedTwoDaysAfterItsCycleEnded() {
        subscription(50, 5, "2026-12-15", "499.00", "500.00");
        assertThat(about(50, "2027-01-05")).isEmpty();
        assertThat(about(50, "2027-01-06")).containsExactly(
                "C10 subscription:C-50 21 day(s) in service up to 2027-01-04 have no monthly fee",
                "C10 subscription:C-50:one-off The one-off fee is not on any invoice");
    }

    @Test
    void aSubscriptionEnteredAfterTheCycleIsNotLateYet() {
        subscription(51, 5, "2026-12-15", "499.00", "500.00");
        jdbc.update("UPDATE contracts SET created_on = '2027-01-05 10:00:00' WHERE contract_id = 51");
        assertThat(about(51, "2027-01-20")).isEmpty();
        assertThat(about(51, "2027-02-06")).hasSize(2);
    }

    @Test
    void aMissingDayIsFoundAlsoWhenLaterDaysAreCharged() {
        subscription(52, 7, "2026-12-07", "310.00", null);
        bill("2027-01-06");
        breakLine(52, "first_day = '2026-12-08', base_amount = 300");
        assertThat(about(52, "2027-01-20")).containsExactly(
                "C10 subscription:C-52 1 day(s) in service up to 2027-01-06 have no monthly fee");
        assertThat(findings("2027-01-20")).contains(
                "C9 account:52 Balance of 1150 Unbilled Receivables is not the unbilled usage and fees");
    }

    @Test
    void aLineWithAnotherAmountIsFound() {
        subscription(53, 9, "2026-12-09", "310.00", null);
        String line = bill("2027-01-08") + "-1";
        breakLine(53, "base_amount = 309.99");
        assertThat(findings("2027-01-20")).contains("C10 invoice-line:" + line
                + " Not the amount of the plan for 2026-12-09 to 2027-01-08");
    }

    @Test
    void anEarnedFeeWithAnotherAmountIsFound() {
        subscription(61, 22, "2026-12-22", "310.00", "50.00");
        bill("2027-01-21");
        assertThat(about(61, "2027-01-22")).isEmpty();
        jdbc.update("UPDATE earned_fee SET amount = amount + 1 WHERE contract_id = 61 AND first_day = '2027-01-01'");
        assertThat(about(61, "2026-12-31")).isEmpty();
        assertThat(about(61, "2027-01-22")).containsExactly(
                "C11 account:61:4200 Balance of 4200 Subscription Revenue is not the earned monthly fees");
        jdbc.update("UPDATE earned_fee SET amount = 40 WHERE contract_id = 61 AND fee_type = 'ONE_OFF'");
        assertThat(about(61, "2026-12-31")).containsExactly(
                "C11 account:61:4300 Balance of 4300 One-off Fee Revenue is not the earned one-off fees");
    }

    @Test
    void aMonthWithoutItsRevenueIsFound() {
        subscription(62, 23, "2026-12-23", "310.00", "50.00");
        assertThat(aboutRevenue(62, "2027-01-01")).isEmpty();       // the run may still come
        assertThat(aboutRevenue(62, "2027-01-02")).containsExactly(
                "C16 subscription:C-62:earned:MONTHLY Fees earned up to 2026-12-31 are not all booked as revenue",
                "C16 subscription:C-62:earned:ONE_OFF Fees earned up to 2026-12-31 are not all booked as revenue");
        earn(62, "2026-12-31");
        assertThat(aboutRevenue(62, "2027-01-02")).isEmpty();
        jdbc.update("UPDATE contracts SET contract_status = 'TERMINATED', contract_end_date = '2026-12-30' WHERE contract_id = 62");
        assertThat(aboutRevenue(62, "2027-01-02")).containsExactly("C16 subscription:C-62:earned:MONTHLY "
                + "More fees are booked as revenue than were earned up to 2026-12-31");
        earn(62, "2026-12-31");
        assertThat(aboutRevenue(62, "2027-01-02")).isEmpty();
    }

    @Test
    void revenueInTheWrongMonthIsFoundAlsoWhenTheTotalIsRight() {
        subscription(63, 24, "2026-12-24", "310.00", null);
        String line = bill("2027-01-23") + "-1";
        jdbc.update("UPDATE earned_fee SET amount = amount - 10 WHERE contract_id = 63 AND first_day = '2026-12-24'");
        assertThat(findings("2027-01-23")).contains(
                "C16 subscription:C-63:earned:MONTHLY Fees earned up to 2026-12-31 are not all booked as revenue",
                "C16 invoice-line:" + line + ":earned The revenue for 2026-12-24 to 2027-01-23 is not the fee on the invoice");
        jdbc.update("UPDATE earned_fee SET amount = amount + 10 WHERE contract_id = 63 AND first_day = '2027-01-01'");
        assertThat(findings("2027-01-23")).noneMatch(f -> f.contains(line));
        assertThat(aboutRevenue(63, "2027-01-23")).hasSize(1);
    }

    /** What slice10-upgrade.sql makes of an earlier invoice: one row for the whole line. */
    @Test
    void anInvoiceFromBeforeSlice10IsNoFinding() {
        subscription(64, 26, "2026-12-26", "310.00", null);
        bill("2027-01-25");
        jdbc.update("UPDATE earned_fee SET amount = 0 WHERE contract_id = 64 AND first_day = '2027-01-01'");
        jdbc.update("UPDATE earned_fee SET last_day = '2027-01-25', amount = 310 WHERE contract_id = 64 AND first_day = '2026-12-26'");
        assertThat(aboutRevenue(64, "2027-01-25")).isEmpty();
        earn(64, "2027-01-31");
        assertThat(aboutRevenue(64, "2027-02-02")).isEmpty();
    }

    @Test
    void daysOutsideTheServiceAreFound() {
        subscription(54, 11, "2026-12-11", "310.00", null);
        String line = bill("2027-01-10") + "-1";
        jdbc.update("UPDATE contracts SET contract_status = 'TERMINATED', contract_end_date = '2027-01-09' WHERE contract_id = 54");
        assertThat(findings("2027-01-20")).contains("C10 invoice-line:" + line
                + " Charges days on which C-54 was not in service");
    }

    @Test
    void daysChargedTwiceAndAnOverlongLineAreFound() {
        subscription(55, 13, "2026-11-13", "310.00", null);
        String invoice = bill("2027-01-12");      // two cycles
        jdbc.update("UPDATE invoice_items SET last_day = '2026-12-13' WHERE contract_id = 55 AND first_day = '2026-11-13'");
        assertThat(findings("2027-01-20")).contains(
                "C10 invoice-line:" + invoice + "-1 Days 2026-11-13 to 2026-12-13 are not in one bill cycle",
                "C10 invoice-line:" + invoice + "-2 Days up to 2026-12-13 of C-55 are charged twice");
    }

    @Test
    void aOneOffFeeChargedAgainIsFound() {
        subscription(56, 16, "2026-12-16", null, "500.00");
        subscriptionOn(56, 57, "2026-12-16", null, "500.00");
        String invoice = bill("2027-01-15");
        // The line of 57 becomes a second one for 56.
        breakLine(57, "contract_id = 56, first_day = '2026-12-17', last_day = '2026-12-17'");
        assertThat(findings("2027-01-20")).contains("C10 subscription:C-57:one-off The one-off fee is not on any invoice",
                "C10 invoice-line:" + invoice + "-2 One-off fee of C-56 is charged again");
    }

    @Test
    void aFeeOnTheInvoiceOfAnotherCustomerIsFound() {
        subscription(58, 18, "2026-12-18", "310.00", null);
        subscription(59, 19, "2026-12-19", "310.00", null);
        String invoice = bill("2027-01-17");
        breakLine(58, "contract_id = 59, first_day = '2026-12-19', last_day = '2027-01-17'");
        assertThat(findings("2027-01-18")).contains("C10 invoice-line:" + invoice
                + "-1 Fee of C-59 is on an invoice of another billing account");
        breakLine(59, "contract_id = 999999");
        assertThat(findings("2027-01-18")).contains("C10 invoice-line:" + invoice + "-1 Fee of a subscription that does not exist");
    }

    @Test
    void aFindingIsSavedWithTheRun() {
        subscription(60, 21, "2026-12-01", "310.00", null);     // 20 of the 30 days from 21 November
        ReconciliationRunEntity run = reconciliation.run(LocalDate.parse("2026-12-22"));
        assertThat(jdbc.queryForObject("SELECT expected_amount || ' ' || actual_amount FROM reconciliation_finding "
                        + "WHERE run_id = ? AND check_code = 'C10_FEES' AND record_ref = 'subscription:C-60'", String.class, run.getId()))
                .isEqualTo("206.67 0.00");
    }
}
