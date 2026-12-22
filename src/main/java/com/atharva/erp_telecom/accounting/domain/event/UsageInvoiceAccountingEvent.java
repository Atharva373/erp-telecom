package com.atharva.erp_telecom.accounting.domain.event;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A usage invoice was issued: DR Accounts Receivable (amount + GST), CR Unbilled Receivables
 * (amount), CR CGST/SGST or IGST output. No revenue line: revenue was booked by
 * UNBILLED_REVENUE_ACCRUED when the usage was rated (KDD-25).
 * Ledger key: companyCode:INVOICE_GENERATED:BILLRUN:invoiceNumber.
 */
@Getter
@Builder
@ToString
public class UsageInvoiceAccountingEvent implements AccountingEvent {

    public static final String SOURCE_SYSTEM = "BILLRUN";

    /** BILLRUN:invoiceNumber */
    private final String sourceTransactionId;
    private final String companyCode;
    private final String currencyCode;
    private final String financeProfileId;
    private final Long invoiceId;
    /** Taxable subtotal: what moves out of Unbilled Receivables. */
    private final BigDecimal amount;
    private final BigDecimal cgstAmount;
    private final BigDecimal sgstAmount;
    private final BigDecimal igstAmount;
    /** End of the bill cycle, or later when that period had closed; decides the posting period. */
    private final LocalDateTime postingDate;

    public String getSourceSystem() {
        return SOURCE_SYSTEM;
    }

    public BigDecimal getTaxAmount() {
        return cgstAmount.add(sgstAmount).add(igstAmount);
    }

    @Override
    public AccountingEventType getEventType() {
        return AccountingEventType.INVOICE_GENERATED;
    }
}
