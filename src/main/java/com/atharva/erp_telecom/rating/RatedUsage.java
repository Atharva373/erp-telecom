package com.atharva.erp_telecom.rating;

import java.math.BigDecimal;

/**
 * @param ratedQuantity quantity in the usage type's canonical unit
 * @param ratePerUnit   price per canonical unit that was applied
 * @param amount        ratedQuantity x ratePerUnit, rounded HALF_UP to 2 decimals
 */
public record RatedUsage(BigDecimal ratedQuantity, BigDecimal ratePerUnit, BigDecimal amount) {
}
