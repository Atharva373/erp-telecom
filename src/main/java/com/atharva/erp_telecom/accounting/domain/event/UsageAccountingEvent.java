package com.atharva.erp_telecom.accounting.domain.event;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Rated usage that is not invoiced yet: DR Unbilled Receivables / CR Usage Revenue.
 * Uses the existing UNBILLED_REVENUE_ACCRUED event type, so the ledger key is
 * companyCode:UNBILLED_REVENUE_ACCRUED:sourceSystem:eventId, or idempotencyKey when that is set.
 */
@Getter
@Builder
@ToString
public class UsageAccountingEvent implements AccountingEvent {

    /** sourceSystem:eventId */
    private final String sourceTransactionId;
    private final String sourceSystem;
    private final String companyCode;
    private final String currencyCode;
    private final String financeProfileId;
    private final String subscriberId;
    private final BigDecimal amount;
    /** When the usage happened, in the ledger time zone; decides the posting period. */
    private final LocalDateTime postingDate;

    /** Set for a corrected version, whose journal must not share the first version's key; otherwise NULL. */
    private final String idempotencyKey;

    @Override
    public AccountingEventType getEventType() {
        return AccountingEventType.UNBILLED_REVENUE_ACCRUED;
    }
}
