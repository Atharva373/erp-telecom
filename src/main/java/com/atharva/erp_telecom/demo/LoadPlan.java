package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * What the load test sends and what it must cost. Record n is the same in every run, so the test can compare each
 * charge with its own calculation, and two runs can be compared with each other.
 *
 * @param month first day of the month in which all usage happens; the service starts on that day
 */
record LoadPlan(int customers, int records, LocalDate month) {

    static final String SUBSCRIBER_PREFIX = "LOAD-";
    static final String SOURCE = "LOAD-SWITCH";
    /** Every 20th record is sent twice, which is 5%. */
    static final int COPY_EVERY = 20;

    static final BigDecimal PER_SECOND = new BigDecimal("0.01");
    static final BigDecimal PER_MB = new BigDecimal("0.05");
    static final BigDecimal PER_SMS = new BigDecimal("0.25");

    static LocalDate lastFullMonth(LocalDate today) {
        return today.withDayOfMonth(1).minusMonths(1);
    }

    static String subscriber(int customer) {
        return SUBSCRIBER_PREFIX + customer;
    }

    static String eventId(int n) {
        return "R" + n;
    }

    UsageEvent event(int n, ZoneId zone) {
        UsageUnit unit = unit(n);
        return new UsageEvent(UsageEvent.SUPPORTED_SCHEMA_VERSION, eventId(n), SOURCE, DemoBase.COMPANY,
                subscriber(n % customers), unit.usageType(), BigDecimal.valueOf(quantity(n)), unit,
                month.plusDays(n % month.lengthOfMonth()).atStartOfDay(zone).plusSeconds(n % 86_000).toInstant());
    }

    /** Worked out here and not with the rating code, which is what the test checks. */
    BigDecimal amount(int n) {
        BigDecimal price = switch (unit(n)) {
            case SECONDS -> PER_SECOND;
            case MB -> PER_MB;
            default -> PER_SMS;
        };
        return price.multiply(BigDecimal.valueOf(quantity(n))).setScale(2, RoundingMode.HALF_UP);
    }

    int copies() {
        return (records + COPY_EVERY - 1) / COPY_EVERY;
    }

    private static UsageUnit unit(int n) {
        return switch (n % 7) {
            case 0, 1, 2, 3 -> UsageUnit.SECONDS;
            case 4, 5 -> UsageUnit.MB;
            default -> UsageUnit.COUNT;
        };
    }

    /** 1 to 997, spread out. An SMS record counts 1 to 3 messages. */
    private static long quantity(int n) {
        long spread = 1 + n * 7919L % 997;
        return unit(n) == UsageUnit.COUNT ? 1 + spread % 3 : spread;
    }
}
