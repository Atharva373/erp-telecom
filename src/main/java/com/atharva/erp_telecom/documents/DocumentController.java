package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.DocumentKind;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.invoicing.enums.InvoiceStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Invoices and credit notes to read, to download and to mail again. Nobody can change or delete one. */
@PreAuthorize("hasAnyRole('ADMIN','FINANCE','AGENT','AUDITOR')")
@RestController
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentSearch search;
    private final DocumentFiles files;
    private final DocumentMails mails;
    private final DocumentMailRepository mailRepository;
    private final InvoiceRepository invoices;

    public record InvoicePages(List<InvoiceRow> invoices, int page, int size, long total) {
    }

    public record CreditNotePages(List<CreditNoteRow> creditNotes, int page, int size, long total) {
    }

    public record CreditNoteDetails(CreditNoteRow creditNote, MailState mail) {
    }

    /** search looks in the number and the customer's name. */
    @GetMapping("/invoices")
    public InvoicePages invoices(@RequestParam(defaultValue = "") String search, @RequestParam(required = false) Long billingAccountId,
                                 @RequestParam(defaultValue = "false") boolean onlyOpen,
                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var found = this.search.invoices(new DocumentSearch.Filter(search, billingAccountId, onlyOpen, page, size));
        return new InvoicePages(found.rows(), page, size, found.total());
    }

    @GetMapping("/invoices/{invoiceNumber}")
    @Transactional(readOnly = true)
    public InvoiceDetails invoice(@PathVariable String invoiceNumber) {
        InvoiceRow row = invoiceRow(invoiceNumber);
        return InvoiceDetails.of(invoices.findByInvoiceNumber(invoiceNumber).orElseThrow(), row,
                search.creditNotesOf(invoiceNumber), mailOf(DocumentKind.INVOICE, invoiceNumber));
    }

    @GetMapping(value = "/invoices/{invoiceNumber}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> invoicePdf(@PathVariable String invoiceNumber) {
        return pdf(DocumentKind.INVOICE, invoiceNumber);
    }

    /** Sends the same PDF again, to the address that the customer has now. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/invoices/{invoiceNumber}/mail")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MailState mailInvoice(@PathVariable String invoiceNumber) {
        InvoiceRow row = invoiceRow(invoiceNumber);
        if (row.status() == InvoiceStatus.ISSUED) {
            throw new ConflictException("Invoice " + invoiceNumber + " is not in the ledger yet; the next bill run posts and mails it");
        }
        return MailState.of(mails.sendAgain(DocumentKind.INVOICE, invoiceNumber, row.billingAccountId()));
    }

    /** search looks in the number, the number of the invoice and the customer's name. */
    @GetMapping("/credit-notes")
    public CreditNotePages creditNotes(@RequestParam(defaultValue = "") String search,
                                       @RequestParam(required = false) Long billingAccountId,
                                       @RequestParam(defaultValue = "0") @Min(0) int page,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var found = this.search.creditNotes(new DocumentSearch.Filter(search, billingAccountId, false, page, size));
        return new CreditNotePages(found.rows(), page, size, found.total());
    }

    @GetMapping("/credit-notes/{creditNoteNumber}")
    public CreditNoteDetails creditNote(@PathVariable String creditNoteNumber) {
        return new CreditNoteDetails(creditNoteRow(creditNoteNumber), mailOf(DocumentKind.CREDIT_NOTE, creditNoteNumber));
    }

    @GetMapping(value = "/credit-notes/{creditNoteNumber}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> creditNotePdf(@PathVariable String creditNoteNumber) {
        return pdf(DocumentKind.CREDIT_NOTE, creditNoteNumber);
    }

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/credit-notes/{creditNoteNumber}/mail")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public MailState mailCreditNote(@PathVariable String creditNoteNumber) {
        return MailState.of(mails.sendAgain(DocumentKind.CREDIT_NOTE, creditNoteNumber,
                creditNoteRow(creditNoteNumber).billingAccountId()));
    }

    private ResponseEntity<byte[]> pdf(DocumentKind kind, String number) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(number + ".pdf").build().toString())
                .body(files.pdf(kind, number));
    }

    private InvoiceRow invoiceRow(String number) {
        return search.invoice(number).orElseThrow(() -> new ResourceNotFoundException("No invoice " + number));
    }

    private CreditNoteRow creditNoteRow(String number) {
        return search.creditNote(number).orElseThrow(() -> new ResourceNotFoundException("No credit note " + number));
    }

    private MailState mailOf(DocumentKind kind, String number) {
        return mailRepository.findByKindAndNumber(kind, number).map(MailState::of).orElse(null);
    }
}
