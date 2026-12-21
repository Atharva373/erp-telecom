package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.usage.UsageType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * One invoice line per usage type: how many usage records, their total quantity in the canonical
 * unit, and the sum of their rated amounts. Amounts were rounded per record in slice 1, so the
 * line is an exact sum and needs no further rounding.
 */
public record UsageInvoiceLine(UsageType usageType, int records, BigDecimal quantity, BigDecimal amount) {

    /** Lines in VOICE, DATA, SMS order; types with no usage get no line. */
    public static List<UsageInvoiceLine> group(List<MediatedUsageEntity> usage) {
        Map<UsageType, UsageInvoiceLine> byType = new EnumMap<>(UsageType.class);
        for (MediatedUsageEntity row : usage) {
            byType.merge(row.getUsageType(),
                    new UsageInvoiceLine(row.getUsageType(), 1, row.getRatedQuantity(), row.getAmount()),
                    UsageInvoiceLine::plus);
        }
        return new ArrayList<>(byType.values());
    }

    public static BigDecimal subtotal(List<UsageInvoiceLine> lines) {
        return lines.stream().map(UsageInvoiceLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Average price per canonical unit, for display; the amount is the sum of rated records. */
    public BigDecimal averageRate() {
        return quantity.signum() == 0 ? BigDecimal.ZERO : amount.divide(quantity, 6, RoundingMode.HALF_UP);
    }

    private UsageInvoiceLine plus(UsageInvoiceLine other) {
        return new UsageInvoiceLine(usageType, records + other.records,
                quantity.add(other.quantity), amount.add(other.amount));
    }
}
