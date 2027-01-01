package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.billing.CreditNoteEntity;
import com.atharva.erp_telecom.billing.CreditNoteRepository;
import com.atharva.erp_telecom.documents.InvoicePage.Line;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneId;

/**
 * Reads a credit note and writes down everything that its PDF shows (CGST rule 53). The names, addresses and the GST rate
 * are those of its invoice. Why the charge was wrong is for our own people and is not printed.
 */
@Service
@RequiredArgsConstructor
public class CreditNotePageService {

    private final CreditNoteRepository creditNotes;
    private final InvoiceRepository invoices;
    private final MediatedUsageRepository usage;
    private final InvoicePageService invoicePages;
    private final ZoneId ledgerZone;

    @Transactional(readOnly = true)
    public CreditNotePage page(String creditNoteNumber) {
        CreditNoteEntity note = creditNotes.findByCreditNoteNumber(creditNoteNumber)
                .orElseThrow(() -> new ResourceNotFoundException("No credit note " + creditNoteNumber));
        InvoiceEntity invoice = invoices.findById(note.getInvoiceId()).orElseThrow();
        InvoicePage printed = invoicePages.page(invoice);
        MediatedUsageEntity charge = usage.findById(note.getUsageId()).orElseThrow();
        String usedOn = Print.date(charge.getOccurredAt().atZone(ledgerZone).toLocalDate());
        Line line = new Line(InvoicePageService.name(charge.getUsageType()), charge.getSubscriberId() + ", " + usedOn,
                Product.MOBILE_SERVICES, Print.quantity(charge.getRatedQuantity()) + InvoicePageService.unit(charge.getUsageType()),
                Print.price(charge.getRatePerUnit()), Print.amount(note.getAmount()));
        return new CreditNotePage(note.getCreditNoteNumber(), Print.date(note.getPostingDate().toLocalDate()), printed.seller(),
                printed.customer(), printed.number(), printed.date(), printed.billingAccount(), printed.placeOfSupply(),
                printed.currency(), line, Print.amount(note.getAmount()),
                InvoicePageService.taxes(InvoicePageService.gstRate(invoice), invoice.getIgstAmount().signum() == 0,
                        note.getCgstAmount(), note.getSgstAmount(), note.getIgstAmount()),
                Print.amount(note.getTotalAmount()));
    }
}
