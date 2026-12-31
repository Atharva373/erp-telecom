package com.atharva.erp_telecom.billing;

/** A subscription of this billing account was activated or ended, maybe on a day in a month that is over. */
public record ServiceDatesChanged(Long billingAccountId) {
}
