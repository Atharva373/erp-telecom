package com.atharva.erp_telecom.finance.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The rate is applied at full precision and only the tax amount is rounded. */
class InvoiceItemTaxTest {

    @Test
    void wholePercentRate() {
        assertThat(InvoiceItemService.taxOn(new BigDecimal("100.00"), 2, new BigDecimal("18")))
                .isEqualByComparingTo("36.00");
    }

    @Test
    void fractionalRatesAreNotRoundedBeforeUse() {
        // The old code rounded 2.5/100 to 0.03 and 0.25/100 to 0.00.
        assertThat(InvoiceItemService.taxOn(new BigDecimal("100.00"), 1, new BigDecimal("2.5")))
                .isEqualByComparingTo("2.50");
        assertThat(InvoiceItemService.taxOn(new BigDecimal("1000.00"), 1, new BigDecimal("0.25")))
                .isEqualByComparingTo("2.50");
    }

    @Test
    void onlyTheFinalAmountIsRounded() {
        assertThat(InvoiceItemService.taxOn(new BigDecimal("9.99"), 3, new BigDecimal("18")))
                .isEqualByComparingTo("5.39"); // 29.97 x 18% = 5.3946
    }
}
