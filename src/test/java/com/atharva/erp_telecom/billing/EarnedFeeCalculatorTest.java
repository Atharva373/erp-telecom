package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.EarnedFeeCalculator.Part;
import com.atharva.erp_telecom.billing.FeeCalculator.Terms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class EarnedFeeCalculatorTest {

    private static LocalDate date(String day) {
        return day == null ? null : LocalDate.parse(day);
    }

    private static Terms terms(int billDay, String start, String end, String monthly, String oneOff, String chargedUntil) {
        return new Terms(billDay, date(start), date(end), new BigDecimal(monthly), oneOff == null ? null : new BigDecimal(oneOff),
                date(chargedUntil), chargedUntil != null);
    }

    private static List<String> earned(Terms terms, String upTo) {
        return EarnedFeeCalculator.upTo(terms, date(upTo)).stream()
                .map(p -> p.type() + " " + p.firstDay() + ".." + p.lastDay() + " " + p.amount()).toList();
    }

    @Test
    void theExampleOfTheDesign() {
        Terms asha = terms(5, "2026-12-15", null, "499.00", "500.00", null);
        assertThat(earned(asha, "2026-12-14")).isEmpty();
        assertThat(earned(asha, "2026-12-31")).containsExactly("ONE_OFF 2026-12-15..2026-12-15 500.00",
                "MONTHLY 2026-12-15..2026-12-31 273.65");
        assertThat(earned(asha, "2027-01-04")).containsExactly("ONE_OFF 2026-12-15..2026-12-15 500.00",
                "MONTHLY 2026-12-15..2026-12-31 273.65", "MONTHLY 2027-01-01..2027-01-04 64.38");
        assertThat(earned(terms(5, "2026-12-15", null, "499.00", "500.00", "2027-01-04"), "2027-02-04"))
                .containsExactly("MONTHLY 2027-01-05..2027-01-31 434.61", "MONTHLY 2027-02-01..2027-02-04 64.39");
    }

    @Test
    void theLastDayOfServiceEndsTheLastPart() {
        assertThat(earned(terms(5, "2026-12-15", "2027-01-25", "499.00", null, "2027-01-04"), "2027-01-31"))
                .containsExactly("MONTHLY 2027-01-05..2027-01-25 338.03");
        assertThat(earned(terms(5, "2026-12-15", "2027-01-04", "499.00", null, "2027-01-04"), "2027-01-31")).isEmpty();
    }

    @Test
    void aBillCycleOfACalendarMonthIsOnePart() {
        assertThat(earned(terms(1, "2027-01-01", null, "499.00", null, null), "2027-02-28"))
                .containsExactly("MONTHLY 2027-01-01..2027-01-31 499.00", "MONTHLY 2027-02-01..2027-02-28 499.00");
    }

    /** For many bill days, starts and fees: the parts of every cycle add up to its invoice line, to the paisa. */
    @Test
    void thePartsAlwaysAddUpToTheInvoiceLines() {
        int compared = 0;
        for (int billDay = 1; billDay <= 31; billDay++) {
            for (String fee : List.of("499.00", "0.01", "99.99", "1234.56")) {
                for (LocalDate start = date("2027-12-28"); start.isBefore(date("2028-01-30")); start = start.plusDays(3)) {
                    Terms terms = new Terms(billDay, start, null, new BigDecimal(fee), null, null, false);
                    LocalDate end = BillCycle.containing(billDay, date("2028-04-15")).end();
                    List<Part> parts = EarnedFeeCalculator.upTo(terms, end);
                    assertThat(parts).allMatch(p -> YearMonth.from(p.firstDay()).equals(YearMonth.from(p.lastDay())));
                    int day = billDay;
                    var perCycle = parts.stream().collect(Collectors.groupingBy(
                            p -> BillCycle.containing(day, p.firstDay()).start(),
                            Collectors.reducing(BigDecimal.ZERO, Part::amount, BigDecimal::add)));
                    for (Fee line : FeeCalculator.due(terms, end)) {
                        assertThat(perCycle.get(BillCycle.containing(day, line.firstDay()).start())).isEqualTo(line.amount());
                        compared++;
                    }
                }
            }
        }
        assertThat(compared).isGreaterThan(5000);
    }

    /** What is booked at a month end stays right when the next days are added. */
    @Test
    void aPartDoesNotChangeWhenTimeGoesOn() {
        Terms terms = terms(17, "2027-01-03", null, "333.33", null, null);
        List<Part> january = EarnedFeeCalculator.upTo(terms, date("2027-01-31"));
        assertThat(EarnedFeeCalculator.upTo(terms, date("2027-04-16"))).startsWith(january.toArray(Part[]::new));
    }
}
