package com.atharva.erp_telecom.billing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * A field that is left out keeps its value; an empty gstin removes it. The other three are here only so that a try
 * to change them is refused instead of ignored: they are fixed (KDD-84).
 */
public record BillingAccountUpdateRequest(
        @Min(0) @Max(BillingAccountRequest.MAX_PAYMENT_DAYS) Integer paymentTermDays,
        String stateCode,
        String gstin,
        String companyCode,
        String currencyCode,
        Integer billCycleDay) {
}
