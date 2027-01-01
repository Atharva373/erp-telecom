package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.domain.event.CreditNoteAccountingEvent;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.receivables.MatchingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Issues the credit note for a usage charge that is on an invoice. Only part of a correction, never on its own. */
@Slf4j
@Service
@RequiredArgsConstructor
public class CreditNoteService {

    private final CreditNoteRepository creditNotes;
    private final InvoiceRepository invoices;
    private final DocumentNumbers numbers;
    private final AccountingService accountingService;
    private final PostingDateRule postingDateRule;
    private final BillingAccountRepository billingAccounts;
    private final MatchingService matching;
    private final ApplicationEventPublisher events;

    /**
     * Credits this charge and its GST and posts the journal, in the caller's transaction, which must hold the
     * lock on the usage row.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CreditNoteEntity issue(MediatedUsageEntity usage) {
        // The billing account first, like everything that changes what a customer owes (see findByIdForUpdate).
        billingAccounts.findByIdForUpdate(usage.getFinanceProfileId());
        // Locked, because the GST depends on the other credit notes of this invoice.
        InvoiceEntity invoice = invoices.findByIdForUpdate(usage.getBilledInvoiceId())
                .orElseThrow(() -> new IllegalStateException("Invoice id " + usage.getBilledInvoiceId() + " does not exist"));
        if (invoice.getJournalEntryId() == null) {
            throw new RepairRefusedException("Invoice " + invoice.getInvoiceNumber()
                    + " is not in the ledger yet; the next bill run posts it");
        }
        GstBreakdown gst = gstToCredit(invoice, usage.getAmount());

        CreditNoteEntity note = new CreditNoteEntity();
        LocalDateTime today = postingDateRule.today();
        note.setCreditNoteNumber(numbers.next(DocumentKind.CREDIT_NOTE, invoice.getCompanyCode(), today.toLocalDate()));
        note.setInvoiceId(invoice.getInvoiceId());
        note.setUsageId(usage.getId());
        note.setFinanceProfileId(invoice.getFinanceProfileId());
        note.setCompanyCode(invoice.getCompanyCode());
        note.setCurrencyCode(invoice.getCurrencyCode());
        note.setAmount(usage.getAmount());
        note.setCgstAmount(gst.cgst());
        note.setSgstAmount(gst.sgst());
        note.setIgstAmount(gst.igst());
        note.setTotalAmount(usage.getAmount().add(gst.total()));

        JournalEntryEntity journal = accountingService.postInTransaction(CreditNoteAccountingEvent.builder()
                .creditNoteNumber(note.getCreditNoteNumber())
                .companyCode(note.getCompanyCode())
                .currencyCode(note.getCurrencyCode())
                .financeProfileId(String.valueOf(note.getFinanceProfileId()))
                .invoiceId(note.getInvoiceId())
                .amount(note.getAmount())
                .cgstAmount(note.getCgstAmount())
                .sgstAmount(note.getSgstAmount())
                .igstAmount(note.getIgstAmount())
                .postingDate(today)
                .build());
        note.setPostingDate(journal.getPostingDate());
        note.setJournalEntryId(journal.getId());
        log.info("Credit note {} of {} for invoice {}", note.getCreditNoteNumber(), note.getTotalAmount(),
                invoice.getInvoiceNumber());
        creditNotes.saveAndFlush(note);
        events.publishEvent(new DocumentIssued(DocumentKind.CREDIT_NOTE, note.getCreditNoteNumber(), note.getFinanceProfileId()));
        // An invoice that was paid already now has too much: that money goes to the next open invoice.
        matching.match(invoice.getFinanceProfileId());
        return note;
    }

    /**
     * The invoice's remaining GST minus the GST on what is left after this credit. Rounding each credit note
     * on its own could credit more tax in total than the invoice charged; this way crediting every charge
     * gives back exactly the invoice's GST (KDD-68).
     */
    private GstBreakdown gstToCredit(InvoiceEntity invoice, BigDecimal amount) {
        BigDecimal subtotal = invoice.getSubTotal();
        BigDecimal cgst = invoice.getCgstAmount();
        BigDecimal sgst = invoice.getSgstAmount();
        BigDecimal igst = invoice.getIgstAmount();
        // The split of the invoice decides, not today's place of supply: the customer may have moved since.
        boolean intraState = igst.signum() == 0;
        for (CreditNoteEntity earlier : creditNotes.findByInvoiceIdOrderById(invoice.getInvoiceId())) {
            subtotal = subtotal.subtract(earlier.getAmount());
            cgst = cgst.subtract(earlier.getCgstAmount());
            sgst = sgst.subtract(earlier.getSgstAmount());
            igst = igst.subtract(earlier.getIgstAmount());
        }
        GstBreakdown left = GstCalculator.from(invoice.getInvoiceItemEntities().get(0).getTaxEntity())
                .calculate(subtotal.subtract(amount), intraState);
        GstBreakdown credit = new GstBreakdown(cgst.subtract(left.cgst()), sgst.subtract(left.sgst()),
                igst.subtract(left.igst()));
        if (credit.cgst().signum() < 0 || credit.sgst().signum() < 0 || credit.igst().signum() < 0) {
            throw new IllegalStateException("GST on invoice " + invoice.getInvoiceNumber()
                    + " does not follow from its tax rate; was the rate changed after it was issued?");
        }
        return credit;
    }
}
