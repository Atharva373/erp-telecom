package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.domain.event.UsageInvoiceAccountingEvent;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import com.atharva.erp_telecom.accounting.service.PostingDateRule;
import com.atharva.erp_telecom.accounting.service.PostingResult;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.finance.persistence.masterdata.TaxEntity;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import com.atharva.erp_telecom.finance.persistence.repository.TaxRepository;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceItemEntity;
import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceParty;
import com.atharva.erp_telecom.invoicing.enums.InvoiceStatus;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.receivables.MatchingService;
import com.atharva.erp_telecom.receivables.PaymentAllocationRepository;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The bill run: turns plan fees and POSTED usage into one GST invoice per billing account per cycle, then posts
 * the invoice journal (slice 2 design, "Flow" and "Safety").
 *
 * <ol>
 *   <li>Post invoices an earlier run left in ISSUED (crash recovery).</li>
 *   <li>For each billing account whose cycle closes on the run date, in its own try/catch:
 *       in transaction A book the fees that are earned by now, collect the fees that are due and the unbilled
 *       usage, save the invoice as ISSUED and mark its usage BILLED.</li>
 *   <li>Post the INVOICE_GENERATED journal outside any transaction (ADR 0001).</li>
 *   <li>In transaction B, set the invoice to POSTED with its journal id.</li>
 * </ol>
 *
 * Safe to run twice or concurrently: unique (finance_profile_id, cycle_end) allows one invoice per
 * account and cycle, uk_invoice_items_fee allows a fee once, markBilled only takes still-unbilled rows, and the ledger key allows one
 * journal per invoice.
 */
@Slf4j
@Service
public class BillRunService {

    static final String GST_TAX_CODE = "GST_STANDARD";

    private final BillingAccountRepository billingAccounts;
    private final MediatedUsageRepository usage;
    private final InvoiceRepository invoices;
    private final FeeService fees;
    private final EarnedFeeService earnedFees;
    private final TaxRepository taxes;
    private final InvoiceParties parties;
    private final DocumentNumbers invoiceNumbers;
    private final AccountingService accountingService;
    private final PostingDateRule postingDateRule;
    private final PaymentAllocationRepository allocations;
    private final MatchingService matching;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;
    private final EntityManager em;
    private final ZoneId ledgerZone;

    public BillRunService(BillingAccountRepository billingAccounts, MediatedUsageRepository usage,
                          InvoiceRepository invoices, FeeService fees, EarnedFeeService earnedFees,
                          TaxRepository taxes, InvoiceParties parties,
                          DocumentNumbers invoiceNumbers, AccountingService accountingService,
                          PostingDateRule postingDateRule, PaymentAllocationRepository allocations, MatchingService matching,
                          TransactionTemplate tx, ApplicationEventPublisher events, EntityManager em, ZoneId ledgerZone) {
        this.billingAccounts = billingAccounts;
        this.usage = usage;
        this.invoices = invoices;
        this.fees = fees;
        this.earnedFees = earnedFees;
        this.taxes = taxes;
        this.parties = parties;
        this.invoiceNumbers = invoiceNumbers;
        this.accountingService = accountingService;
        this.postingDateRule = postingDateRule;
        this.allocations = allocations;
        this.matching = matching;
        this.tx = tx;
        this.events = events;
        this.em = em;
        this.ledgerZone = ledgerZone;
    }

    public BillRunResult run(LocalDate runDate) {
        log.info("Bill run started for runDate={}", runDate);
        List<String> numbers = new ArrayList<>();
        Set<String> problems = new LinkedHashSet<>();
        int resumed = 0, created = 0, skipped = 0, failed = 0, due = 0;

        // 1. Crash recovery first: invoices saved by an earlier run whose journal is not confirmed.
        for (InvoiceEntity issued : invoices.findByStatusAndFinanceProfileIdNotNullOrderByInvoiceId(InvoiceStatus.ISSUED)) {
            try {
                post(issued);
                resumed++;
                numbers.add(issued.getInvoiceNumber());
            } catch (RuntimeException e) {
                failed++;
                log.warn("Could not post ISSUED invoice {}; it stays ISSUED for the next run", issued.getInvoiceNumber(), e);
            }
        }

        // 2. New invoices for every account whose cycle closes today. One failure never stops the run.
        for (FinanceProfile account : billingAccounts.findActiveBillingAccounts()) {
            Optional<BillCycle> cycle = BillCycle.closingOn(account.getBillCycleDay(), runDate);
            if (cycle.isEmpty()) {
                continue;
            }
            due++;
            try {
                Optional<InvoiceEntity> invoice = issue(account, cycle.get());
                if (invoice.isEmpty()) {
                    skipped++;
                    continue;
                }
                created++;
                numbers.add(invoice.get().getInvoiceNumber());
                try {
                    post(invoice.get());
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Invoice {} issued but not posted; the next run will post it",
                            invoice.get().getInvoiceNumber(), e);
                }
            } catch (BillingRefusedException e) {
                failed++;
                if (problems.add(e.getMessage())) {
                    log.warn("Billing account {} not billed: {}", account.getFinanceProfileId(), e.getMessage());
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("Bill run failed for billing account {}", account.getFinanceProfileId(), e);
            }
        }

        // 3. Money that customers paid too much goes to the new invoices. A run that crashed before this is caught up.
        for (Long accountId : allocations.findAccountsToMatch()) {
            try {
                matching.match(accountId);
            } catch (RuntimeException e) {
                failed++;
                log.warn("Could not use the money of billing account {}; the next run will", accountId, e);
            }
        }

        BillRunResult result = new BillRunResult(runDate, due, created, resumed, skipped, failed, numbers,
                List.copyOf(problems));
        log.info("Bill run finished: {}", result);
        return result;
    }

    /**
     * Transaction A: save the invoice as ISSUED and mark its usage BILLED, together or not at all.
     * Empty when there is nothing to bill or another run already billed this account and cycle.
     */
    Optional<InvoiceEntity> issue(FinanceProfile account, BillCycle cycle) {
        Long accountId = account.getFinanceProfileId();
        if (invoices.findByFinanceProfileIdAndCycleEnd(accountId, cycle.end()).isPresent()) {
            log.info("Billing account {} already invoiced for cycle ending {}", accountId, cycle.end());
            return Optional.empty();
        }

        try {
            return tx.execute(status -> {
                // First: the invoice takes its fees out of Unbilled Receivables, and settles what is earned.
                earnedFees.earn(accountId, cycle.end());
                List<InvoiceFee> dueFees = fees.due(account, cycle.end());
                // Usage on or before the cycle end, in the ledger time zone: strictly before the next day starts.
                var usedBefore = cycle.end().plusDays(1).atStartOfDay(ledgerZone).toInstant();
                List<MediatedUsageEntity> rows = usage.findUnbilled(accountId, usedBefore);
                if (rows.isEmpty() && dueFees.isEmpty()) {
                    log.info("Billing account {} has no fees and no unbilled usage up to {}; no invoice", accountId, cycle.end());
                    return Optional.<InvoiceEntity>empty();
                }

                InvoiceEntity invoice = newInvoice(account, cycle, dueFees, UsageInvoiceLine.group(rows));
                invoices.saveAndFlush(invoice);   // unique (finance_profile_id, cycle_end) checked here
                List<Long> rowIds = rows.stream().map(MediatedUsageEntity::getId).toList();
                int marked = rowIds.isEmpty() ? 0 : usage.markBilled(rowIds, invoice.getInvoiceId());
                if (marked != rowIds.size()) {
                    // Another run billed some of these rows after we read them: undo everything.
                    throw new ConcurrentBillingException(accountId, rowIds.size(), marked);
                }
                return Optional.of(invoice);
            });
        } catch (DataIntegrityViolationException | ConcurrentBillingException e) {
            log.info("Billing account {} cycle {} billed by a concurrent run; skipped ({})",
                    accountId, cycle.end(), e.getMessage());
            return Optional.empty();
        }
    }

    /** Post the journal outside any transaction, then transaction B marks the invoice POSTED. */
    void post(InvoiceEntity invoice) {
        UsageInvoiceAccountingEvent event = UsageInvoiceAccountingEvent.builder()
                .sourceTransactionId(UsageInvoiceAccountingEvent.SOURCE_SYSTEM + ":" + invoice.getInvoiceNumber())
                .companyCode(invoice.getCompanyCode())
                .currencyCode(invoice.getCurrencyCode())
                .financeProfileId(String.valueOf(invoice.getFinanceProfileId()))
                .invoiceId(invoice.getInvoiceId())
                .amount(invoice.getSubTotal())
                .cgstAmount(zeroIfNull(invoice.getCgstAmount()))
                .sgstAmount(zeroIfNull(invoice.getSgstAmount()))
                .igstAmount(zeroIfNull(invoice.getIgstAmount()))
                .postingDate(postingDateRule.dateFor(invoice.getCompanyCode(), invoice.getInvoiceDate()))
                .build();

        PostingResult result = accountingService.process(event);
        Long journalId = result.journal().getId();
        LocalDateTime postingDate = result.journal().getPostingDate();
        tx.executeWithoutResult(status -> {
            InvoiceEntity fresh = invoices.findById(invoice.getInvoiceId()).orElseThrow();
            fresh.setStatus(InvoiceStatus.POSTED);
            fresh.setJournalEntryId(journalId);
            fresh.setPostingDate(postingDate);
            events.publishEvent(new DocumentIssued(DocumentKind.INVOICE, fresh.getInvoiceNumber(), fresh.getFinanceProfileId()));
        });
        invoice.setStatus(InvoiceStatus.POSTED);
        invoice.setJournalEntryId(journalId);
        invoice.setPostingDate(postingDate);
        log.info("Invoice {} POSTED, journal {}{}", invoice.getInvoiceNumber(), journalId,
                result.duplicate() ? " (journal already existed)" : "");
    }

    private InvoiceEntity newInvoice(FinanceProfile account, BillCycle cycle, List<InvoiceFee> dueFees,
                                     List<UsageInvoiceLine> usageLines) {
        BigDecimal subtotal = dueFees.stream().map(f -> f.fee().amount())
                .reduce(UsageInvoiceLine.subtotal(usageLines), BigDecimal::add);
        InvoiceParty seller = parties.seller(account.getCompanyCode());
        InvoiceParty customer = parties.customerToBill(account, subtotal);
        TaxEntity tax = gstRate(cycle.end());
        GstBreakdown gst = GstCalculator.from(tax)
                .calculate(subtotal, seller.stateCode(), account.getPlaceOfSupplyStateCode());
        String number = invoiceNumbers.next(DocumentKind.INVOICE, account.getCompanyCode(), cycle.end());

        InvoiceEntity invoice = new InvoiceEntity();
        invoice.setInvoiceNumber(number);
        // A reference is enough for the foreign key; it does not load the customer.
        invoice.setBusinessEntity(em.getReference(BusinessEntity.class,
                account.getBusinessEntity().getBusinessEntityId()));
        invoice.setFinanceProfileId(account.getFinanceProfileId());
        invoice.setCompanyCode(account.getCompanyCode());
        invoice.setCurrencyCode(account.getCurrencyCode());
        invoice.setSeller(seller);
        invoice.setCustomer(customer);
        invoice.setPlaceOfSupply(account.getPlaceOfSupplyStateCode());
        invoice.setGstRate(tax.getIgstPercentage());
        invoice.setCycleStart(cycle.start());
        invoice.setCycleEnd(cycle.end());
        // Dated at the end of the cycle, so the journal lands in the same period as the usage while that is open.
        invoice.setInvoiceDate(cycle.end().atTime(LocalTime.of(23, 59, 59)));
        int termDays = account.getPaymentTermDays() == null ? 0 : account.getPaymentTermDays();
        invoice.setDueDate(cycle.end().plusDays(termDays));
        invoice.setStatus(InvoiceStatus.ISSUED);
        invoice.setSubTotal(subtotal);
        invoice.setCgstAmount(gst.cgst());
        invoice.setSgstAmount(gst.sgst());
        invoice.setIgstAmount(gst.igst());
        invoice.setTaxTotal(gst.total());
        invoice.setTotalAmount(subtotal.add(gst.total()));

        int n = 1;
        for (InvoiceFee due : dueFees) {
            InvoiceItemEntity item = newItem(number + "-" + n++, due.fee().amount(), tax);
            item.setProduct(due.subscription().getProduct());
            item.setServiceCode(due.subscription().getProduct().getServiceCode());
            item.setContractId(due.subscription().getContractId());
            item.setFeeType(due.fee().type());
            item.setFirstDay(due.fee().firstDay());
            item.setLastDay(due.fee().lastDay());
            item.setQuantity(1);
            item.setUnitPrice(due.fee().price());
            item.setAdditionalInfo(due.description());
            invoice.addItem(item);
        }
        for (UsageInvoiceLine line : usageLines) {
            InvoiceItemEntity item = newItem(number + "-" + n++, line.amount(), tax);
            // Calls, data and messages are all part of the mobile service.
            item.setServiceCode(Product.MOBILE_SERVICES);
            item.setUsageType(line.usageType());
            item.setQuantity(line.records());
            item.setUsageQuantity(line.quantity());
            item.setUnitPrice(line.ratePerUnit());
            invoice.addItem(item);
        }
        return invoice;
    }

    private static InvoiceItemEntity newItem(String number, BigDecimal amount, TaxEntity tax) {
        InvoiceItemEntity item = new InvoiceItemEntity();
        item.setInvoiceItemNumber(number);
        item.setBaseAmount(amount);
        // GST is computed once on the invoice subtotal (KDD-27), not per line.
        item.setTaxAmount(BigDecimal.ZERO);
        item.setTotalAmount(amount);
        item.setTaxEntity(tax);
        return item;
    }

    private TaxEntity gstRate(LocalDate onDate) {
        TaxEntity tax = taxes.findByTaxCode(GST_TAX_CODE)
                .orElseThrow(() -> new IllegalStateException("Tax " + GST_TAX_CODE + " is not configured"));
        boolean effective = Boolean.TRUE.equals(tax.getActive())
                && (tax.getEffectiveFrom() == null || !tax.getEffectiveFrom().isAfter(onDate))
                && (tax.getEffectiveTo() == null || !tax.getEffectiveTo().isBefore(onDate));
        if (!effective) {
            throw new IllegalStateException("Tax " + GST_TAX_CODE + " is not effective on " + onDate);
        }
        return tax;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /** Thrown inside transaction A to roll it back when another run billed the same usage first. */
    static class ConcurrentBillingException extends RuntimeException {
        ConcurrentBillingException(Long accountId, int expected, int marked) {
            super("billing account " + accountId + ": expected to mark " + expected + " usage rows, marked " + marked);
        }
    }
}
