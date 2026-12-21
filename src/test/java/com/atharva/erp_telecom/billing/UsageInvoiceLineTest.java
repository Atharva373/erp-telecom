package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.usage.UsageType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UsageInvoiceLineTest {

    private static MediatedUsageEntity row(UsageType type, String quantity, String amount) {
        MediatedUsageEntity r = new MediatedUsageEntity();
        r.setUsageType(type);
        r.setRatedQuantity(new BigDecimal(quantity));
        r.setAmount(new BigDecimal(amount));
        return r;
    }

    @Test
    void groupsByUsageTypeInEnumOrderAndSumsExactly() {
        List<UsageInvoiceLine> lines = UsageInvoiceLine.group(List.of(
                row(UsageType.SMS, "1", "1.00"),
                row(UsageType.VOICE, "125", "12.50"),
                row(UsageType.VOICE, "60", "6.00")));

        assertThat(lines).extracting(UsageInvoiceLine::usageType).containsExactly(UsageType.VOICE, UsageType.SMS);
        UsageInvoiceLine voice = lines.get(0);
        assertThat(voice.records()).isEqualTo(2);
        assertThat(voice.quantity()).isEqualByComparingTo("185");
        assertThat(voice.amount()).isEqualByComparingTo("18.50");
        assertThat(voice.averageRate()).isEqualByComparingTo("0.10");
        assertThat(UsageInvoiceLine.subtotal(lines)).isEqualByComparingTo("19.50");
    }

    @Test
    void noUsageMeansNoLines() {
        assertThat(UsageInvoiceLine.group(List.of())).isEmpty();
        assertThat(UsageInvoiceLine.subtotal(List.of())).isEqualByComparingTo("0");
    }
}
