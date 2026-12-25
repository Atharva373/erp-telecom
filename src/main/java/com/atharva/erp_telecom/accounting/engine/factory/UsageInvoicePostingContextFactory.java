package com.atharva.erp_telecom.accounting.engine.factory;

import com.atharva.erp_telecom.accounting.domain.event.AccountingEvent;
import com.atharva.erp_telecom.accounting.domain.event.UsageInvoiceAccountingEvent;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.context.PostingVariableKey;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import org.springframework.stereotype.Component;

/**
 * Feeds the INVOICE_GENERATED posting rule. The rule reads #AMOUNT, its three parts, #TAX_AMOUNT and
 * the three GST variables; the ones that do not apply are zero and their lines are skipped by
 * JournalBuilder.
 */
@Component
public class UsageInvoicePostingContextFactory implements PostingContextFactory {

    @Override
    public PostingContext createContext(AccountingEvent event) {
        UsageInvoiceAccountingEvent invoice = (UsageInvoiceAccountingEvent) event;

        PostingContext context = PostingContext.builder()
                .sourceTransactionId(invoice.getSourceTransactionId())
                .sourceSystem(invoice.getSourceSystem())
                .companyCode(invoice.getCompanyCode())
                .currencyCode(invoice.getCurrencyCode())
                .eventType(invoice.getEventType())
                .postingDate(invoice.getPostingDate())
                .financeProfileId(invoice.getFinanceProfileId())
                .financeProfileType(FinanceProfileType.AR)
                .build();

        context.putVar(PostingVariableKey.AMOUNT, invoice.getAmount());
        context.putVar(PostingVariableKey.USAGE_AMOUNT, invoice.getUsageAmount());
        context.putVar(PostingVariableKey.MONTHLY_FEE_AMOUNT, invoice.getMonthlyFeeAmount());
        context.putVar(PostingVariableKey.ONE_OFF_FEE_AMOUNT, invoice.getOneOffFeeAmount());
        context.putVar(PostingVariableKey.TAX_AMOUNT, invoice.getTaxAmount());
        context.putVar(PostingVariableKey.CGST_AMOUNT, invoice.getCgstAmount());
        context.putVar(PostingVariableKey.SGST_AMOUNT, invoice.getSgstAmount());
        context.putVar(PostingVariableKey.IGST_AMOUNT, invoice.getIgstAmount());
        context.putVar(PostingVariableKey.INVOICE_ID, invoice.getInvoiceId());
        context.putVar(PostingVariableKey.FINANCE_PROFILE_ID, invoice.getFinanceProfileId());
        return context;
    }

    @Override
    public Class<? extends AccountingEvent> supports() {
        return UsageInvoiceAccountingEvent.class;
    }
}
