package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.finance.persistence.masterdata.TaxEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * GST for one invoice, from its taxable subtotal (decisions KDD-26, KDD-27).
 *
 * <ul>
 *   <li>Supplier state (company) = place of supply (billing account): CGST + SGST.</li>
 *   <li>Otherwise: IGST.</li>
 *   <li>Tax is rounded once, HALF_UP to 2 decimals, on the whole subtotal. CGST gets the rounded
 *       half and SGST the remainder, so the two halves always add up to the total:
 *       18% of 12.50 = 2.25 = 1.13 + 1.12, not 1.13 + 1.13.</li>
 * </ul>
 *
 * Never use {@code TaxEntity.getTotalTaxPercentage()} here: it adds CGST, SGST and IGST (36%).
 */
public final class GstCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private final BigDecimal cgstRate;
    private final BigDecimal sgstRate;
    private final BigDecimal igstRate;

    /** Rates in percent, e.g. 9, 9 and 18. */
    public GstCalculator(BigDecimal cgstRate, BigDecimal sgstRate, BigDecimal igstRate) {
        this.cgstRate = requireRate(cgstRate, "cgstRate");
        this.sgstRate = requireRate(sgstRate, "sgstRate");
        this.igstRate = requireRate(igstRate, "igstRate");
        if (cgstRate.compareTo(sgstRate) != 0) {
            // GST law sets CGST and SGST equal; the half-split below relies on it.
            throw new IllegalArgumentException("CGST and SGST rates must be equal: " + cgstRate + " vs " + sgstRate);
        }
    }

    /** TaxEntity stores Double; BigDecimal.valueOf keeps 9.0 as 9.0 instead of a binary fraction. */
    public static GstCalculator from(TaxEntity tax) {
        return new GstCalculator(
                BigDecimal.valueOf(tax.getCgstPercentage()),
                BigDecimal.valueOf(tax.getSgstPercentage()),
                BigDecimal.valueOf(tax.getIgstPercentage()));
    }

    public GstBreakdown calculate(BigDecimal subtotal, String supplierStateCode, String placeOfSupplyStateCode) {
        Objects.requireNonNull(subtotal, "subtotal");
        if (subtotal.signum() < 0) {
            throw new IllegalArgumentException("Negative subtotal " + subtotal + "; credits are a credit note, not an invoice");
        }
        if (isBlank(supplierStateCode) || isBlank(placeOfSupplyStateCode)) {
            throw new IllegalStateException("GST needs both the company state code and the billing account's place of supply");
        }

        if (supplierStateCode.trim().equals(placeOfSupplyStateCode.trim())) {
            BigDecimal tax = percent(subtotal, cgstRate.add(sgstRate));
            BigDecimal cgst = tax.divide(TWO, 2, RoundingMode.HALF_UP);
            return new GstBreakdown(cgst, tax.subtract(cgst), zero());
        }
        return new GstBreakdown(zero(), zero(), percent(subtotal, igstRate));
    }

    private static BigDecimal percent(BigDecimal amount, BigDecimal rate) {
        return amount.multiply(rate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal zero() {
        return BigDecimal.ZERO.setScale(2);
    }

    private static BigDecimal requireRate(BigDecimal rate, String name) {
        Objects.requireNonNull(rate, name);
        if (rate.signum() < 0) {
            throw new IllegalArgumentException(name + " must not be negative");
        }
        return rate;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
