package com.atharva.erp_telecom.accounting.engine.context;

public enum PostingVariableKey {
    AMOUNT,
    TAX_AMOUNT,
    // GST split for INVOICE_GENERATED: CGST + SGST for an intra-state supply, IGST for inter-state.
    // The unused ones are zero, and JournalBuilder skips zero lines.
    CGST_AMOUNT,
    SGST_AMOUNT,
    IGST_AMOUNT,
    // What an invoice subtotal (AMOUNT) consists of: usage leaves Unbilled Receivables, fees become revenue.
    USAGE_AMOUNT,
    MONTHLY_FEE_AMOUNT,
    ONE_OFF_FEE_AMOUNT,
    DISCOUNT_AMOUNT,

    CUSTOMER_ID,
    FINANCE_PROFILE_ID,

    INVOICE_ID,
    PAYMENT_ID,

    PRODUCT_ID,
    SERVICE_ID,

    COMPANY_CODE,
    CURRENCY_CODE,

    SOURCE_TRANSACTION_ID
}
