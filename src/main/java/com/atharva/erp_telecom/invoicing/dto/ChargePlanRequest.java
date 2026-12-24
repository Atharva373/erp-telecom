package com.atharva.erp_telecom.invoicing.dto;

import com.atharva.erp_telecom.invoicing.enums.BillingCycle;
import com.atharva.erp_telecom.salesorder.enums.PlanType;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/** A charge that is left out is 0. Usage prices are not here: they have start dates and are added separately. */
public record ChargePlanRequest(
        @NotNull PlanType planType,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal recurringCharge,
        @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal oneOffCharge,
        @NotNull BillingCycle billingCycle,
        @Positive Integer validityDays,
        @NotBlank String currency,
        boolean defaultPlan) {
}
