package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.FeeCalculator.Terms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FeeCalculatorTest {

    private static final BigDecimal MONTHLY = new BigDecimal("499.00");
    private static final BigDecimal ONE_OFF = new BigDecimal("500.00");

    /** Every fee as "type first..last amount". */
    private static List<String> due(Terms terms, String cycleEnd) {
        return FeeCalculator.due(terms, LocalDate.parse(cycleEnd)).stream()
                .map(f -> f.type() + " " + f.firstDay() + ".." + f.lastDay() + " " + f.amount()).toList();
    }

    private static Terms monthly(int billDay, String start, String end, String chargedUntil) {
        return new Terms(billDay, LocalDate.parse(start), date(end), MONTHLY, null, date(chargedUntil), false);
    }

    private static LocalDate date(String day) {
        return day == null ? null : LocalDate.parse(day);
    }

    @Test
    void aFullCycleCostsTheWholeFee() {
        assertThat(due(monthly(1, "2026-11-20", null, "2026-11-30"), "2026-12-31"))
                .containsExactly("MONTHLY 2026-12-01..2026-12-31 499.00");
        assertThat(due(monthly(15, "2026-01-01", null, "2026-12-14"), "2027-01-14"))
                .containsExactly("MONTHLY 2026-12-15..2027-01-14 499.00");
    }

    @Test
    void theFirstInvoiceHasTheOneOffFeeAndTheDaysInService() {
        Terms terms = new Terms(1, LocalDate.parse("2026-12-11"), null, MONTHLY, ONE_OFF, null, false);
        assertThat(due(terms, "2026-12-31"))   // 499 x 21 / 31, the example in the design
                .containsExactly("ONE_OFF 2026-12-11..2026-12-11 500.00", "MONTHLY 2026-12-11..2026-12-31 338.03");
    }

    @Test
    void theLastDayOfServiceCounts() {
        assertThat(due(monthly(1, "2026-11-01", "2026-12-01", "2026-11-30"), "2026-12-31"))
                .containsExactly("MONTHLY 2026-12-01..2026-12-01 16.10");
        assertThat(due(monthly(1, "2026-12-05", "2026-12-05", null), "2026-12-31"))
                .containsExactly("MONTHLY 2026-12-05..2026-12-05 16.10");
    }

    @Test
    void daysMissedInEarlierCyclesGetTheirOwnLines() {
        assertThat(due(monthly(1, "2026-12-29", null, null), "2027-01-31"))
                .containsExactly("MONTHLY 2026-12-29..2026-12-31 48.29", "MONTHLY 2027-01-01..2027-01-31 499.00");
        assertThat(due(monthly(1, "2026-10-01", "2026-12-10", "2026-10-31"), "2027-01-31"))
                .containsExactly("MONTHLY 2026-11-01..2026-11-30 499.00", "MONTHLY 2026-12-01..2026-12-10 160.97");
    }

    @Test
    void shortMonthsAreDividedByTheirOwnDays() {
        assertThat(due(monthly(1, "2027-02-15", null, null), "2027-02-28"))
                .containsExactly("MONTHLY 2027-02-15..2027-02-28 249.50");
        assertThat(due(monthly(31, "2027-01-01", null, "2027-01-30"), "2027-02-27"))   // 31 Jan to 27 Feb
                .containsExactly("MONTHLY 2027-01-31..2027-02-27 499.00");
    }

    @Test
    void nothingIsDueTwiceBeforeTheStartOrAfterTheEnd() {
        assertThat(due(monthly(1, "2026-12-11", null, "2026-12-31"), "2026-12-31")).isEmpty();
        assertThat(due(monthly(1, "2027-01-01", null, null), "2026-12-31")).isEmpty();
        assertThat(due(monthly(1, "2026-11-01", "2026-11-30", "2026-11-30"), "2026-12-31")).isEmpty();
        assertThat(due(new Terms(1, LocalDate.parse("2026-12-11"), null, null, ONE_OFF, null, true), "2026-12-31")).isEmpty();
    }

    @Test
    void plansWithoutFeesAndFeesThatRoundToNothingGiveNoLine() {
        LocalDate lastDay = LocalDate.parse("2026-12-31");
        assertThat(due(new Terms(1, lastDay, null, null, BigDecimal.ZERO, null, false), "2026-12-31")).isEmpty();
        assertThat(due(new Terms(1, lastDay, null, new BigDecimal("0.10"), null, null, false), "2026-12-31")).isEmpty();
    }
}
