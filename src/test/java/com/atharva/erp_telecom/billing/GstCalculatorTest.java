package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.finance.persistence.masterdata.TaxEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GstCalculatorTest {

    private final GstCalculator gst = new GstCalculator(new BigDecimal("9"), new BigDecimal("9"), new BigDecimal("18"));

    @Test
    void intraStateSplitsTheRoundedTaxSoTheHalvesAddUp() {
        GstBreakdown b = gst.calculate(new BigDecimal("12.50"), "27", "27");

        assertThat(b.cgst()).isEqualByComparingTo("1.13");
        assertThat(b.sgst()).isEqualByComparingTo("1.12");
        assertThat(b.igst()).isEqualByComparingTo("0");
        assertThat(b.total()).isEqualByComparingTo("2.25");
        assertThat(b.intraState()).isTrue();
    }

    @Test
    void interStateIsAllIgst() {
        GstBreakdown b = gst.calculate(new BigDecimal("12.50"), "27", "29");

        assertThat(b.cgst()).isEqualByComparingTo("0");
        assertThat(b.sgst()).isEqualByComparingTo("0");
        assertThat(b.igst()).isEqualByComparingTo("2.25");
        assertThat(b.intraState()).isFalse();
    }

    @ParameterizedTest(name = "{0} -> total {1} = {2} + {3}")
    @CsvSource({
            "12.50, 2.25, 1.13, 1.12",
            "10.01, 1.80, 0.90, 0.90",   // 1.8018 rounds down
            "0.03,  0.01, 0.01, 0.00",   // 0.0054 -> 0.01; the half 0.005 rounds up, SGST takes the rest
            "100,   18.00, 9.00, 9.00",
            "0,     0.00, 0.00, 0.00"
    })
    void taxIsRoundedOnceAndNeverDrifts(String subtotal, String total, String cgst, String sgst) {
        GstBreakdown b = gst.calculate(new BigDecimal(subtotal), "27", "27");

        assertThat(b.total()).isEqualByComparingTo(total);
        assertThat(b.cgst()).isEqualByComparingTo(cgst);
        assertThat(b.sgst()).isEqualByComparingTo(sgst);
        assertThat(b.cgst().add(b.sgst())).isEqualByComparingTo(b.total());
    }

    @Test
    void readsRatesFromTheTaxRowAndTheTotalIsWhatACustomerPays() {
        TaxEntity row = new TaxEntity();
        row.setCgstPercentage(new BigDecimal("9"));
        row.setSgstPercentage(new BigDecimal("9"));
        row.setIgstPercentage(new BigDecimal("18"));
        assertThat(row.getTotalTaxPercentage()).isEqualByComparingTo("18"); // not 36, which is all three together

        assertThat(GstCalculator.from(row).calculate(new BigDecimal("12.50"), "27", "27").total())
                .isEqualByComparingTo("2.25");
    }

    @Test
    void missingPlaceOfSupplyIsAMasterDataError() {
        assertThatThrownBy(() -> gst.calculate(new BigDecimal("12.50"), "27", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsNegativeSubtotalAndUnequalHalves() {
        assertThatThrownBy(() -> gst.calculate(new BigDecimal("-1"), "27", "27"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GstCalculator(new BigDecimal("9"), new BigDecimal("6"), new BigDecimal("18")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
