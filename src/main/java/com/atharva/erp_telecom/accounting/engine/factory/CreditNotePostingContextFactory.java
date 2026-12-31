package com.atharva.erp_telecom.accounting.engine.factory;

import com.atharva.erp_telecom.accounting.domain.event.AccountingEvent;
import com.atharva.erp_telecom.accounting.domain.event.CreditNoteAccountingEvent;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.context.PostingVariableKey;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import org.springframework.stereotype.Component;

/** Feeds the CREDIT_NOTE_ISSUED posting rule, which reads the same variables as the invoice rule. */
@Component
public class CreditNotePostingContextFactory implements PostingContextFactory {

    @Override
    public PostingContext createContext(AccountingEvent event) {
        CreditNoteAccountingEvent note = (CreditNoteAccountingEvent) event;

        PostingContext context = PostingContext.builder()
                .sourceTransactionId(note.getSourceTransactionId())
                .sourceSystem(CreditNoteAccountingEvent.SOURCE_SYSTEM)
                .companyCode(note.getCompanyCode())
                .currencyCode(note.getCurrencyCode())
                .eventType(note.getEventType())
                .postingDate(note.getPostingDate())
                .financeProfileId(note.getFinanceProfileId())
                .financeProfileType(FinanceProfileType.AR)
                .build();

        context.putVar(PostingVariableKey.AMOUNT, note.getAmount());
        context.putVar(PostingVariableKey.TAX_AMOUNT, note.getTaxAmount());
        context.putVar(PostingVariableKey.CGST_AMOUNT, note.getCgstAmount());
        context.putVar(PostingVariableKey.SGST_AMOUNT, note.getSgstAmount());
        context.putVar(PostingVariableKey.IGST_AMOUNT, note.getIgstAmount());
        context.putVar(PostingVariableKey.INVOICE_ID, note.getInvoiceId());
        context.putVar(PostingVariableKey.FINANCE_PROFILE_ID, note.getFinanceProfileId());
        return context;
    }

    @Override
    public Class<? extends AccountingEvent> supports() {
        return CreditNoteAccountingEvent.class;
    }
}
