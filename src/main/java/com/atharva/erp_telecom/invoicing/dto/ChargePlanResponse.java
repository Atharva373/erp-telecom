package com.atharva.erp_telecom.invoicing.dto;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

@Setter
@Getter
public class ChargePlanResponse {
    private Long chargePlanId;
    private String planType;     // PREPAID or POSTPAID
    private BigDecimal recurringCharge;
    private BigDecimal oneOffCharge;
    private BigDecimal ratePerUnit;
    private Integer validityDays;
    private String currency;

}
