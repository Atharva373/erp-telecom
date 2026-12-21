package com.atharva.erp_telecom.billing;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Optional;

/**
 * One bill cycle of a billing account: from {@code start} to {@code end}, both inclusive.
 *
 * <p>{@code billCycleDay} (1 to 31, from FinanceProfile) is the day of the month a cycle STARTS.
 * Day 1 bills calendar months (Dec 1 to Dec 31); day 15 bills Nov 15 to Dec 14. In a month that
 * is too short for the day (31 in February), the cycle starts on the month's last day, so cycles
 * stay back to back: every date belongs to exactly one cycle.
 *
 * <p>A cycle closes on the day before the next one starts; that is the day the bill run bills it.
 */
public record BillCycle(LocalDate start, LocalDate end) {

    public BillCycle {
        if (start == null || end == null || end.isBefore(start)) {
            throw new IllegalArgumentException("Invalid bill cycle " + start + " to " + end);
        }
    }

    /**
     * The cycle that closes on {@code runDate}, or empty when no cycle of this billing account
     * closes that day.
     */
    public static Optional<BillCycle> closingOn(int billCycleDay, LocalDate runDate) {
        validate(billCycleDay);
        LocalDate nextStart = runDate.plusDays(1);
        YearMonth nextMonth = YearMonth.from(nextStart);
        if (!nextStart.equals(startIn(nextMonth, billCycleDay))) {
            return Optional.empty();
        }
        return Optional.of(new BillCycle(startIn(nextMonth.minusMonths(1), billCycleDay), runDate));
    }

    /** The cycle that contains {@code date}. */
    public static BillCycle containing(int billCycleDay, LocalDate date) {
        validate(billCycleDay);
        YearMonth month = YearMonth.from(date);
        LocalDate start = startIn(month, billCycleDay);
        if (date.isBefore(start)) {
            month = month.minusMonths(1);
            start = startIn(month, billCycleDay);
        }
        LocalDate nextStart = startIn(month.plusMonths(1), billCycleDay);
        return new BillCycle(start, nextStart.minusDays(1));
    }

    public boolean contains(LocalDate date) {
        return !date.isBefore(start) && !date.isAfter(end);
    }

    private static LocalDate startIn(YearMonth month, int billCycleDay) {
        return month.atDay(Math.min(billCycleDay, month.lengthOfMonth()));
    }

    private static void validate(int billCycleDay) {
        if (billCycleDay < 1 || billCycleDay > 31) {
            throw new IllegalArgumentException("billCycleDay must be 1 to 31, was " + billCycleDay);
        }
    }
}
