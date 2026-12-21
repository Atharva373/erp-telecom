package com.atharva.erp_telecom.billing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillCycleTest {

    private static LocalDate d(String s) {
        return LocalDate.parse(s);
    }

    @Test
    void dayOneBillsCalendarMonthsAndClosesOnTheLastDay() {
        assertThat(BillCycle.closingOn(1, d("2026-12-31")))
                .contains(new BillCycle(d("2026-12-01"), d("2026-12-31")));
        assertThat(BillCycle.closingOn(1, d("2026-12-30"))).isEmpty();
        assertThat(BillCycle.closingOn(1, d("2027-02-28")))
                .contains(new BillCycle(d("2027-02-01"), d("2027-02-28")));
    }

    @Test
    void midMonthCycleRunsFromTheCycleDayToTheDayBefore() {
        assertThat(BillCycle.closingOn(15, d("2026-12-14")))
                .contains(new BillCycle(d("2026-11-15"), d("2026-12-14")));
        assertThat(BillCycle.closingOn(15, d("2026-12-15"))).isEmpty();
    }

    @Test
    void cycleDayLongerThanTheMonthStartsOnItsLastDay() {
        // Day 31: Jan 31 to Feb 27, then Feb 28 to Mar 30 (2027 is not a leap year).
        assertThat(BillCycle.closingOn(31, d("2027-02-27")))
                .contains(new BillCycle(d("2027-01-31"), d("2027-02-27")));
        assertThat(BillCycle.closingOn(31, d("2027-03-30")))
                .contains(new BillCycle(d("2027-02-28"), d("2027-03-30")));
        // 2028 is a leap year: the February cycle starts on the 29th.
        assertThat(BillCycle.closingOn(31, d("2028-02-28")))
                .contains(new BillCycle(d("2028-01-31"), d("2028-02-28")));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 15, 28, 29, 30, 31})
    void cyclesAreBackToBackAndCoverEveryDayExactlyOnce(int billCycleDay) {
        LocalDate day = d("2027-01-01");
        LocalDate lastEnd = null;
        int closings = 0;
        while (day.isBefore(d("2029-01-01"))) {
            BillCycle containing = BillCycle.containing(billCycleDay, day);
            assertThat(containing.contains(day)).isTrue();
            var closing = BillCycle.closingOn(billCycleDay, day);
            if (closing.isPresent()) {
                closings++;
                assertThat(closing.get()).isEqualTo(containing);
                if (lastEnd != null) {
                    assertThat(closing.get().start()).isEqualTo(lastEnd.plusDays(1));
                }
                lastEnd = closing.get().end();
            }
            day = day.plusDays(1);
        }
        assertThat(closings).isEqualTo(24); // one per month over two years
    }

    @Test
    void rejectsAnImpossibleCycleDay() {
        assertThatThrownBy(() -> BillCycle.closingOn(0, d("2026-12-31"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BillCycle.closingOn(32, d("2026-12-31"))).isInstanceOf(IllegalArgumentException.class);
    }
}
