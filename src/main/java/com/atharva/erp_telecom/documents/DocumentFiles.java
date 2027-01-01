package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** The PDFs of invoices and credit notes. The first time one is needed it is made and kept; after that it never changes. */
@Service
@RequiredArgsConstructor
public class DocumentFiles {

    private final DocumentFileRepository files;
    private final InvoicePageService invoicePages;
    private final CreditNotePageService creditNotePages;
    private final PdfWriter writer;

    /** Not in a transaction: making a PDF must not hold a database connection. */
    public byte[] pdf(DocumentKind kind, String number) {
        Optional<DocumentFileEntity> kept = files.findByKindAndNumber(kind, number);
        if (kept.isPresent()) {
            return kept.get().getContent();
        }
        byte[] pdf = switch (kind) {
            case INVOICE -> writer.write("invoice", invoicePages.page(number));
            case CREDIT_NOTE -> writer.write("credit-note", creditNotePages.page(number));
        };
        files.keepFirst(kind.name(), number, pdf);
        // Two at once: both get the file of the one that was first.
        return files.findByKindAndNumber(kind, number).orElseThrow().getContent();
    }
}
