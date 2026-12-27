package com.atharva.erp_telecom.accounting.domain.event;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Plan fees of one billing account were earned by days of service: DR Unbilled Receivables, CR Subscription Revenue
 * (monthly fees), CR One-off Fee Revenue. Fees that turn out not to be earned are taken back with the sides swapped.
 * There is no GST yet, it comes with the invoice.
 * Ledger key: companyCode:eventType:EARNED:billingAccountId-number.
 */
@Getter
@Builder
@ToString
public class EarnedFeesAccountingEvent implements AccountingEvent {

    public static final String SOURCE_SYSTEM = "EARNED";

    private final Long billingAccountId;
    /** Different for every journal of the billing account. */
    private final long number;
    private final String companyCode;
    private final String currencyCode;
    private final BigDecimal monthlyFeeAmount;
    private final BigDecimal oneOffFeeAmount;
    private final boolean takenBack;
    private final LocalDateTime postingDate;

    public BigDecimal getAmount() {
        return monthlyFeeAmount.add(oneOffFeeAmount);
    }

    @Override
    public String getSourceTransactionId() {
        return SOURCE_SYSTEM + ":" + billingAccountId + "-" + number;
    }

    @Override
    public AccountingEventType getEventType() {
        return takenBack ? AccountingEventType.REVENUE_REVERSAL : AccountingEventType.REVENUE_RECOGNIZED_SUBSCRIPTION;
    }
}
