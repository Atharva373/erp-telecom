package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.FeeCalculator.Terms;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * What a subscription has earned up to a day and what is not on an invoice yet, in one part per calendar month and
 * bill cycle. FeeCalculator decides what the customer pays; this decides in which month it is revenue.
 *
 * <p>The parts of a cycle always add up to its invoice line. Each one is the fee from the start of the line up to
 * its last day, minus the parts before it, so rounding cannot leave a difference.
 */
public final class EarnedFeeCalculator {

    private EarnedFeeCalculator() {
    }

    /** Both days are included. The first day identifies the part, also when the last day changes later. */
    public record Part(FeeType type, LocalDate firstDay, LocalDate lastDay, BigDecimal amount) {
    }

    /** The one-off fee, earned on the first day of service, then the monthly parts, oldest first. */
    public static List<Part> upTo(Terms terms, LocalDate day) {
        List<Part> parts = new ArrayList<>();
        for (Fee fee : FeeCalculator.due(terms, day)) {
            if (fee.type() == FeeType.ONE_OFF) {
                parts.add(new Part(fee.type(), fee.firstDay(), fee.lastDay(), fee.amount()));
            } else {
                split(terms.billCycleDay(), fee, parts);
            }
        }
        return parts;
    }

    private static void split(int billCycleDay, Fee fee, List<Part> parts) {
        BigDecimal before = BigDecimal.ZERO;
        LocalDate first = fee.firstDay();
        while (!first.isAfter(fee.lastDay())) {
            LocalDate monthEnd = YearMonth.from(first).atEndOfMonth();
            LocalDate last = monthEnd.isAfter(fee.lastDay()) ? fee.lastDay() : monthEnd;
            BigDecimal upToLast = FeeCalculator.monthly(billCycleDay, fee.price(), fee.firstDay(), last);
            parts.add(new Part(fee.type(), first, last, upToLast.subtract(before)));
            before = upToLast;
            first = last.plusDays(1);
        }
    }
}
