package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.billing.BillingAccountRepository;
import com.atharva.erp_telecom.billing.CreditNoteEntity;
import com.atharva.erp_telecom.billing.CreditNoteRepository;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.invoicing.enums.InvoiceStatus;
import com.atharva.erp_telecom.receivables.PaymentMatcher.Invoice;
import com.atharva.erp_telecom.receivables.PaymentMatcher.Match;
import com.atharva.erp_telecom.receivables.PaymentMatcher.Money;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Uses the money of a billing account for its open invoices. Called after everything that changes one of them: a
 * payment, a new invoice, a credit note and a reversal. Running it again changes nothing, so whatever a crash left
 * undone is done by the next call.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MatchingService {

    private final BillingAccountRepository billingAccounts;
    private final InvoiceRepository invoices;
    private final CreditNoteRepository creditNotes;
    private final PaymentRepository payments;
    private final PaymentAllocationRepository allocations;
    private final Clock ledgerClock;

    /** Only invoices that are in the ledger take part. Locks the billing account. */
    @Transactional
    public void match(Long billingAccountId) {
        billingAccounts.findByIdForUpdate(billingAccountId)
                .orElseThrow(() -> new ResourceNotFoundException("Billing account " + billingAccountId + " not found"));
        Map<Long, InvoiceEntity> posted = invoices
                .findByFinanceProfileIdAndStatusOrderByInvoiceId(billingAccountId, InvoiceStatus.POSTED).stream()
                .collect(Collectors.toMap(InvoiceEntity::getInvoiceId, Function.identity()));
        Map<Long, BigDecimal> credited = creditNotes.findByFinanceProfileId(billingAccountId).stream()
                .collect(Collectors.groupingBy(CreditNoteEntity::getInvoiceId,
                        Collectors.reducing(BigDecimal.ZERO, CreditNoteEntity::getTotalAmount, BigDecimal::add)));

        List<Match> changes = PaymentMatcher.changes(
                posted.values().stream().map(i -> new Invoice(i.getInvoiceId(), i.getDueDate(),
                        i.getTotalAmount().subtract(credited.getOrDefault(i.getInvoiceId(), BigDecimal.ZERO)))).toList(),
                payments.findByFinanceProfileIdOrderById(billingAccountId).stream()
                        .map(p -> new Money(p.getId(), p.getReceivedOn(), p.usableAmount())).toList(),
                allocations.findMatched(billingAccountId));

        LocalDateTime now = LocalDateTime.now(ledgerClock);
        for (Match change : changes) {
            // An invoice can have a later date than today when its cycle was billed early.
            LocalDateTime invoiced = posted.get(change.invoiceId()).getPostingDate();
            allocations.save(new PaymentAllocationEntity(change.paymentId(), change.invoiceId(), change.amount(),
                    invoiced.isAfter(now) ? invoiced : now));
        }
        if (!changes.isEmpty()) {
            allocations.flush();
            log.info("Billing account {}: {} change(s) in what its payments pay", billingAccountId, changes.size());
        }
    }
}
