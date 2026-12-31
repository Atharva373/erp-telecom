package com.atharva.erp_telecom.accounting.domain.event;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * A customer paid. DR Bank, CR Accounts Receivable, for the whole payment: which invoices it pays does not change
 * what the customer owes. Ledger key: companyCode:PAYMENT_RECEIVED_POSTPAID:PAYMENT:paymentNumber.
 */
@Getter
@Builder
@ToString
public class PaymentAccountingEvent implements AccountingEvent {

    public static final String SOURCE_SYSTEM = "PAYMENT";

    private final String paymentNumber;
    private final String companyCode;
    private final String currencyCode;
    private final String financeProfileId;
    private final BigDecimal amount;
    private final LocalDateTime postingDate;

    @Override
    public String getSourceTransactionId() {
        return SOURCE_SYSTEM + ":" + paymentNumber;
    }

    @Override
    public AccountingEventType getEventType() {
        return AccountingEventType.PAYMENT_RECEIVED_POSTPAID;
    }
}
