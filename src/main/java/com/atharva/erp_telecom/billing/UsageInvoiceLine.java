package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.usage.UsageType;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One invoice line per usage type and price: how many usage records, their total quantity in the
 * canonical unit, the price, and the sum of their rated amounts. A price change inside a cycle gives two
 * lines, so the customer can check quantity x price (KDD-78). Amounts were rounded per record when the usage
 * was rated, so the line is an exact sum; with many records it can differ from quantity x price by that rounding.
 */
public record UsageInvoiceLine(UsageType usageType, BigDecimal ratePerUnit, int records, BigDecimal quantity,
                               BigDecimal amount) {

    /**
     * Lines in VOICE, DATA, SMS order, and within a type in the order the prices first appear in the usage.
     * The bill run passes usage by time of use, so the older price comes first. No usage gives no line.
     */
    public static List<UsageInvoiceLine> group(List<MediatedUsageEntity> usage) {
        Map<Key, UsageInvoiceLine> byPrice = new LinkedHashMap<>();
        for (MediatedUsageEntity row : usage) {
            byPrice.merge(new Key(row.getUsageType(), row.getRatePerUnit().stripTrailingZeros()),
                    new UsageInvoiceLine(row.getUsageType(), row.getRatePerUnit(), 1, row.getRatedQuantity(), row.getAmount()),
                    UsageInvoiceLine::plus);
        }
        List<UsageInvoiceLine> lines = new ArrayList<>(byPrice.values());
        lines.sort(Comparator.comparing(UsageInvoiceLine::usageType));   // stable: keeps the order of the prices
        return lines;
    }

    public static BigDecimal subtotal(List<UsageInvoiceLine> lines) {
        return lines.stream().map(UsageInvoiceLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private UsageInvoiceLine plus(UsageInvoiceLine other) {
        return new UsageInvoiceLine(usageType, ratePerUnit, records + other.records,
                quantity.add(other.quantity), amount.add(other.amount));
    }

    /** BigDecimal equality looks at the scale too, so the price is stored here without trailing zeros. */
    private record Key(UsageType usageType, BigDecimal ratePerUnit) {
    }
}
