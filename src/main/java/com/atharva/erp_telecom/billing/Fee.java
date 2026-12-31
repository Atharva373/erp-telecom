package com.atharva.erp_telecom.billing;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One fee to put on an invoice: one line. Both days are included.
 *
 * @param price  the plan's fee for a whole cycle, or the one-off fee
 * @param amount what is charged: less than the price when the subscription ran for part of the cycle
 */
public record Fee(FeeType type, LocalDate firstDay, LocalDate lastDay, BigDecimal price, BigDecimal amount) {
}
