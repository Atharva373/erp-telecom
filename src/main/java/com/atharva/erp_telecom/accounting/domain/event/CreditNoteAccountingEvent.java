package com.atharva.erp_telecom.accounting.domain.event;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A credit note took one usage charge off an invoice: the exact opposite of UsageInvoiceAccountingEvent for
 * that charge. DR Unbilled Receivables (amount), DR CGST/SGST or IGST output, CR Accounts Receivable.
 * Ledger key: companyCode:CREDIT_NOTE_ISSUED:CORRECTION:creditNoteNumber.
 */
@Getter
@Builder
@ToString
public class CreditNoteAccountingEvent implements AccountingEvent {

    public static final String SOURCE_SYSTEM = "CORRECTION";

    private final String creditNoteNumber;
    private final String companyCode;
    private final String currencyCode;
    private final String financeProfileId;
    private final Long invoiceId;
    /** Without GST: what moves back to Unbilled Receivables. */
    private final BigDecimal amount;
    private final BigDecimal cgstAmount;
    private final BigDecimal sgstAmount;
    private final BigDecimal igstAmount;
    private final LocalDateTime postingDate;

    @Override
    public String getSourceTransactionId() {
        return SOURCE_SYSTEM + ":" + creditNoteNumber;
    }

    public BigDecimal getTaxAmount() {
        return cgstAmount.add(sgstAmount).add(igstAmount);
    }

    @Override
    public AccountingEventType getEventType() {
        return AccountingEventType.CREDIT_NOTE_ISSUED;
    }
}
