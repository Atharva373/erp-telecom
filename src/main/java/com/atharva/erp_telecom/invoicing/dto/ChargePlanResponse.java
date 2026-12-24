package com.atharva.erp_telecom.invoicing.dto;

import com.atharva.erp_telecom.invoicing.enums.BillingCycle;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.salesorder.enums.PlanType;

import java.math.BigDecimal;

public record ChargePlanResponse(Long chargePlanId, PlanType planType, BigDecimal recurringCharge,
                                 BigDecimal oneOffCharge, BillingCycle billingCycle, Integer validityDays,
                                 String currency, boolean defaultPlan) {

    public static ChargePlanResponse of(ChargePlan p) {
        return new ChargePlanResponse(p.getChargePlanId(), p.getPlanType(), p.getRecurringCharge(),
                p.getOneOffCharge(), p.getBillingCycle(), p.getValidityDays(), p.getCurrency(), p.isDefault());
    }
}
