package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** What a customer reads in the mail around the PDF. */
@Component
@RequiredArgsConstructor
public class MailTexts {

    private final InvoicePageService invoices;
    private final CreditNotePageService creditNotes;

    record Text(String sender, String subject, String body) {
    }

    Text of(DocumentKind kind, String number) {
        return switch (kind) {
            case INVOICE -> invoice(invoices.page(number));
            case CREDIT_NOTE -> creditNote(creditNotes.page(number));
        };
    }

    private static Text invoice(InvoicePage page) {
        return new Text(page.seller().name(), "Invoice " + page.number() + " from " + page.seller().name(), """
                Dear %s,

                Your invoice for %s is attached.

                Invoice number: %s
                Amount: %s %s
                Due date: %s

                Please give the invoice number with your payment.

                %s
                """.formatted(page.customer().name(), page.period(), page.number(), page.currency(), page.total(), page.dueDate(),
                page.seller().name()));
    }

    private static Text creditNote(CreditNotePage page) {
        return new Text(page.seller().name(), "Credit note " + page.number() + " from " + page.seller().name(), """
                Dear %s,

                We have corrected a charge on invoice %s. Your credit note is attached.

                Credit note number: %s
                Amount credited: %s %s

                This amount lowers what you owe. If the invoice is paid already, it goes to your next invoice.

                %s
                """.formatted(page.customer().name(), page.invoiceNumber(), page.number(), page.currency(), page.total(),
                page.seller().name()));
    }
}
