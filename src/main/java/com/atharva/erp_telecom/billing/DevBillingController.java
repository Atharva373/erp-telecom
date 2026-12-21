package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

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
        out.put("lines", i.getInvoiceItemEntities().stream().map(l -> {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("usageType", l.getUsageType());
            line.put("records", l.getQuantity());
            line.put("quantity", l.getUsageQuantity());
            line.put("averageRate", l.getUnitPrice());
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
