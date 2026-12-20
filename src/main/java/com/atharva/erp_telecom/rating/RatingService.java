package com.atharva.erp_telecom.rating;

import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Flat-rate rating: amount = canonical quantity x rate per canonical unit.
 * Rounds exactly once, at the end; rounding intermediate values would let
 * many small events drift away from the true total.
 */
@Service
public class RatingService {

    public static final int MONEY_SCALE = 2;

    public RatedUsage rate(UsageType usageType, BigDecimal quantity, UsageUnit unit, BigDecimal ratePerUnit) {
        if (ratePerUnit == null) {
            throw new InvalidUsageEventException("No usage rate configured for " + usageType);
        }
        if (ratePerUnit.signum() < 0) {
            throw new InvalidUsageEventException("Negative usage rate " + ratePerUnit);
        }
        if (unit.usageType() != usageType) {
            throw new InvalidUsageEventException("unit " + unit + " does not fit usageType " + usageType);
        }
        BigDecimal ratedQuantity = unit.toCanonical(quantity);
        BigDecimal amount = ratedQuantity.multiply(ratePerUnit).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        return new RatedUsage(ratedQuantity, ratePerUnit, amount);
    }
}
