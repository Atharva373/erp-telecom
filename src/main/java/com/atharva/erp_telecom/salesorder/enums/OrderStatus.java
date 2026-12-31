package com.atharva.erp_telecom.salesorder.enums;

public enum OrderStatus {
    CREATED,
    /** Its subscriptions exist and usage can be charged to them. */
    ACTIVATED,
    PENDING,
    PAID,
    CANCELLED,
    VOID
}
