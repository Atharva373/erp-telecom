package com.atharva.erp_telecom.accounting.engine.factory;

import com.atharva.erp_telecom.accounting.domain.event.AccountingEvent;
import com.atharva.erp_telecom.accounting.domain.event.UsageAccountingEvent;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.context.PostingVariableKey;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import org.springframework.stereotype.Component;

/**
 * Picked up automatically by PostingContextFactoryResolver (it maps event class -> factory).
 * The posting rule for UNBILLED_REVENUE_ACCRUED reads #AMOUNT for both of its lines.
 */
@Component
public class UsagePostingContextFactory implements PostingContextFactory {

    @Override
    public PostingContext createContext(AccountingEvent event) {
        UsageAccountingEvent usage = (UsageAccountingEvent) event;

        PostingContext context = PostingContext.builder()
                .sourceTransactionId(usage.getSourceTransactionId())
                .sourceSystem(usage.getSourceSystem())
                .idempotencyKey(usage.getIdempotencyKey())
                .companyCode(usage.getCompanyCode())
                .currencyCode(usage.getCurrencyCode())
                .eventType(usage.getEventType())
                .postingDate(usage.getPostingDate())
                .financeProfileId(usage.getFinanceProfileId())
                .financeProfileType(FinanceProfileType.AR)
                .build();

        context.putVar(PostingVariableKey.AMOUNT, usage.getAmount());
        context.putVar(PostingVariableKey.FINANCE_PROFILE_ID, usage.getFinanceProfileId());
        return context;
    }

    @Override
    public Class<? extends AccountingEvent> supports() {
        return UsageAccountingEvent.class;
    }
}
