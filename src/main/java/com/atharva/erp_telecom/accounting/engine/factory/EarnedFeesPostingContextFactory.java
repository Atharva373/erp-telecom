package com.atharva.erp_telecom.accounting.engine.factory;

import com.atharva.erp_telecom.accounting.domain.event.AccountingEvent;
import com.atharva.erp_telecom.accounting.domain.event.EarnedFeesAccountingEvent;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.context.PostingVariableKey;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import org.springframework.stereotype.Component;

/** Feeds the posting rules for REVENUE_RECOGNIZED_SUBSCRIPTION and REVENUE_REVERSAL. */
@Component
public class EarnedFeesPostingContextFactory implements PostingContextFactory {

    @Override
    public PostingContext createContext(AccountingEvent event) {
        EarnedFeesAccountingEvent earned = (EarnedFeesAccountingEvent) event;
        String billingAccount = String.valueOf(earned.getBillingAccountId());

        PostingContext context = PostingContext.builder()
                .sourceTransactionId(earned.getSourceTransactionId())
                .sourceSystem(EarnedFeesAccountingEvent.SOURCE_SYSTEM)
                .companyCode(earned.getCompanyCode())
                .currencyCode(earned.getCurrencyCode())
                .eventType(earned.getEventType())
                .postingDate(earned.getPostingDate())
                .financeProfileId(billingAccount)
                .financeProfileType(FinanceProfileType.AR)
                .build();

        context.putVar(PostingVariableKey.AMOUNT, earned.getAmount());
        context.putVar(PostingVariableKey.MONTHLY_FEE_AMOUNT, earned.getMonthlyFeeAmount());
        context.putVar(PostingVariableKey.ONE_OFF_FEE_AMOUNT, earned.getOneOffFeeAmount());
        context.putVar(PostingVariableKey.FINANCE_PROFILE_ID, billingAccount);
        return context;
    }

    @Override
    public Class<? extends AccountingEvent> supports() {
        return EarnedFeesAccountingEvent.class;
    }
}
