package com.atharva.erp_telecom.accounting.engine.factory;

import com.atharva.erp_telecom.accounting.domain.event.AccountingEvent;
import com.atharva.erp_telecom.accounting.domain.event.PaymentAccountingEvent;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.context.PostingVariableKey;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import org.springframework.stereotype.Component;

/** Feeds the PAYMENT_RECEIVED_POSTPAID posting rule. */
@Component
public class PaymentPostingContextFactory implements PostingContextFactory {

    @Override
    public PostingContext createContext(AccountingEvent event) {
        PaymentAccountingEvent payment = (PaymentAccountingEvent) event;

        PostingContext context = PostingContext.builder()
                .sourceTransactionId(payment.getSourceTransactionId())
                .sourceSystem(PaymentAccountingEvent.SOURCE_SYSTEM)
                .companyCode(payment.getCompanyCode())
                .currencyCode(payment.getCurrencyCode())
                .eventType(payment.getEventType())
                .postingDate(payment.getPostingDate())
                .financeProfileId(payment.getFinanceProfileId())
                .financeProfileType(FinanceProfileType.AR)
                .build();

        context.putVar(PostingVariableKey.AMOUNT, payment.getAmount());
        context.putVar(PostingVariableKey.FINANCE_PROFILE_ID, payment.getFinanceProfileId());
        return context;
    }

    @Override
    public Class<? extends AccountingEvent> supports() {
        return PaymentAccountingEvent.class;
    }
}
