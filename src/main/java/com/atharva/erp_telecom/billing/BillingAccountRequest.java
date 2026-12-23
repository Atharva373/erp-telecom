package com.atharva.erp_telecom.billing;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** billCycleDay is the day of the month a cycle starts, see {@link BillCycle}. Without a gstin the customer is a consumer. */
public record BillingAccountRequest(
        @NotBlank String companyCode,
        @NotBlank String currencyCode,
        @NotNull @Min(1) @Max(31) Integer billCycleDay,
        @NotNull @Min(0) @Max(BillingAccountRequest.MAX_PAYMENT_DAYS) Integer paymentTermDays,
        @NotBlank String stateCode,
        String gstin) {

    static final int MAX_PAYMENT_DAYS = 180;
}
