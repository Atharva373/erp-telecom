package com.atharva.erp_telecom.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Which fees of one subscription belong on the invoice of a bill cycle.
 *
 * <p>The monthly fee is charged at the end of the cycle, for the days in service. Days of earlier cycles that
 * were never charged, because the activation was entered late or a bill run was missed, are charged now, with
 * one line per cycle.
 */
public final class FeeCalculator {

    private FeeCalculator() {
    }

    /**
     * What decides the fees of a subscription.
     *
     * @param endDate        last day of service, or null while it runs
     * @param monthlyFee     null or 0 when the plan has none
     * @param chargedUntil   last day that has a monthly fee already, or null
     * @param oneOffCharged  whether the one-off fee is on an invoice already
     */
    public record Terms(int billCycleDay, LocalDate startDate, LocalDate endDate, BigDecimal monthlyFee,
                        BigDecimal oneOffFee, LocalDate chargedUntil, boolean oneOffCharged) {
    }

    /** One-off fee first, then the monthly fees, oldest first. Empty when nothing is due. */
    public static List<Fee> due(Terms terms, LocalDate cycleEnd) {
        List<Fee> fees = new ArrayList<>();
        if (terms.startDate().isAfter(cycleEnd)) {
            return fees;
        }
        if (isCharged(terms.oneOffFee()) && !terms.oneOffCharged()) {
            fees.add(new Fee(FeeType.ONE_OFF, terms.startDate(), terms.startDate(), terms.oneOffFee(), terms.oneOffFee()));
        }
        if (isCharged(terms.monthlyFee())) {
            LocalDate last = terms.endDate() == null || terms.endDate().isAfter(cycleEnd) ? cycleEnd : terms.endDate();
            LocalDate day = terms.chargedUntil() == null ? terms.startDate() : terms.chargedUntil().plusDays(1);
            while (!day.isAfter(last)) {
                BillCycle cycle = BillCycle.containing(terms.billCycleDay(), day);
                LocalDate until = cycle.end().isAfter(last) ? last : cycle.end();
                BigDecimal amount = monthly(terms.billCycleDay(), terms.monthlyFee(), day, until);
                if (amount.signum() > 0) {   // one day of a very small fee can round to nothing
                    fees.add(new Fee(FeeType.MONTHLY, day, until, terms.monthlyFee(), amount));
                }
                day = until.plusDays(1);
            }
        }
        return fees;
    }

    /** The monthly fee for days of one bill cycle, both included. */
    static BigDecimal monthly(int billCycleDay, BigDecimal fee, LocalDate first, LocalDate last) {
        BillCycle cycle = BillCycle.containing(billCycleDay, first);
        return fee.multiply(BigDecimal.valueOf(days(first, last)))
                .divide(BigDecimal.valueOf(days(cycle.start(), cycle.end())), 2, RoundingMode.HALF_UP);
    }

    private static long days(LocalDate first, LocalDate last) {
        return ChronoUnit.DAYS.between(first, last) + 1;
    }

    private static boolean isCharged(BigDecimal fee) {
        return fee != null && fee.signum() > 0;
    }
}
