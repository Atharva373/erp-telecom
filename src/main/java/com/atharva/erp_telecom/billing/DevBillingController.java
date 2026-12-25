package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.receivables.PaymentAllocationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Demo helper so Postman can start a bill run and read an invoice back (KDD-28). Like
 * /dev/usage it only exists when photon.dev.endpoints.enabled=true and still needs a JWT.
 * The scheduled BillRunJob and this endpoint call the same BillRunService.
 */
// ADMIN only: a bill run issues and posts invoices for every due account.
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/billing")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevBillingController {

    private final BillRunService billRunService;
    private final InvoiceRepository invoiceRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final CreditNoteRepository creditNotes;
    private final PaymentAllocationRepository allocations;

    /** Bills every account whose cycle closes on runDate, e.g. POST /dev/billing/runs?runDate=2026-12-31 */
    @PostMapping("/runs")
    public BillRunResult run(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate runDate) {
        return billRunService.run(runDate);
    }

    /** The invoice with its lines and, once POSTED, its journal. */
    @GetMapping("/invoices/{invoiceNumber}")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> invoice(@PathVariable String invoiceNumber) {
        return invoiceRepository.findByInvoiceNumber(invoiceNumber)
                .map(i -> ResponseEntity.ok(view(i)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message", "No invoice " + invoiceNumber)));
    }

    /** One credit note with its journal. */
    @GetMapping("/credit-notes/{creditNoteNumber}")
    @Transactional(readOnly = true)
    public Map<String, Object> creditNote(@PathVariable String creditNoteNumber) {
        CreditNoteEntity note = creditNotes.findByCreditNoteNumber(creditNoteNumber)
                .orElseThrow(() -> new ResourceNotFoundException("No credit note " + creditNoteNumber));
        Map<String, Object> out = view(note);
        journalEntryRepository.findById(note.getJournalEntryId()).ifPresent(j -> out.put("journal", journal(j)));
        return out;
    }

    private static Map<String, Object> view(CreditNoteEntity c) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("creditNoteNumber", c.getCreditNoteNumber());
        out.put("issuedOn", c.getPostingDate());
        out.put("amount", c.getAmount());
        out.put("cgst", c.getCgstAmount());
        out.put("sgst", c.getSgstAmount());
        out.put("igst", c.getIgstAmount());
        out.put("totalAmount", c.getTotalAmount());
        return out;
    }

    private Map<String, Object> view(InvoiceEntity i) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("invoiceNumber", i.getInvoiceNumber());
        out.put("status", i.getStatus());
        out.put("billingAccountId", i.getFinanceProfileId());
        out.put("companyCode", i.getCompanyCode());
        out.put("cycleStart", i.getCycleStart());
        out.put("cycleEnd", i.getCycleEnd());
        out.put("invoiceDate", i.getInvoiceDate());
        out.put("dueDate", i.getDueDate());
        out.put("currencyCode", i.getCurrencyCode());
        out.put("subTotal", i.getSubTotal());
        out.put("cgst", i.getCgstAmount());
        out.put("sgst", i.getSgstAmount());
        out.put("igst", i.getIgstAmount());
        out.put("taxTotal", i.getTaxTotal());
        out.put("totalAmount", i.getTotalAmount());
        // The invoice stays as it was issued; what the customer owes for it is total minus credit notes
        // and payments.
        List<CreditNoteEntity> credits = creditNotes.findByInvoiceIdOrderById(i.getInvoiceId());
        out.put("creditNotes", credits.stream().map(DevBillingController::view).toList());
        BigDecimal afterCredits = credits.stream().map(CreditNoteEntity::getTotalAmount)
                .reduce(i.getTotalAmount(), BigDecimal::subtract);
        BigDecimal paid = allocations.sumPaid(i.getInvoiceId());
        out.put("totalAfterCredits", afterCredits);
        out.put("paid", paid);
        out.put("open", afterCredits.subtract(paid));
        out.put("lines", i.getInvoiceItemEntities().stream().map(l -> {
            Map<String, Object> line = new LinkedHashMap<>();
            if (l.getFeeType() != null) {
                line.put("feeType", l.getFeeType());
                line.put("description", l.getAdditionalInfo());
                line.put("subscriptionId", l.getContractId());
                line.put("firstDay", l.getFirstDay());
                line.put("lastDay", l.getLastDay());
                line.put("fee", l.getUnitPrice());
                line.put("amount", l.getBaseAmount());
                return line;
            }
            line.put("usageType", l.getUsageType());
            line.put("records", l.getQuantity());
            line.put("quantity", l.getUsageQuantity());
            line.put("ratePerUnit", l.getUnitPrice());
            line.put("amount", l.getBaseAmount());
            return line;
        }).toList());
        if (i.getJournalEntryId() != null) {
            journalEntryRepository.findById(i.getJournalEntryId()).ifPresent(j -> out.put("journal", journal(j)));
        }
        return out;
    }

    private Map<String, Object> journal(JournalEntryEntity j) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", j.getId());
        out.put("idempotencyKey", j.getIdempotencyKey());
        out.put("eventType", j.getEventType());
        out.put("postingDate", j.getPostingDate());
        out.put("totalDebit", j.getTotalDebit());
        out.put("totalCredit", j.getTotalCredit());
        out.put("balanced", j.isBalanced());
        List<Map<String, Object>> lines = j.getLines().stream().map(l -> {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("account", l.getAccountCode());
            line.put("name", l.getAccountName());
            line.put("type", l.getEntryType());
            line.put("amount", l.getAmount());
            return line;
        }).toList();
        out.put("lines", lines);
        return out;
    }
}
