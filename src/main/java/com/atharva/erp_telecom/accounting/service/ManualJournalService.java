package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.dto.JournalResponse;
import com.atharva.erp_telecom.accounting.dto.ManualJournalRequest;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.enums.EntryType;
import com.atharva.erp_telecom.accounting.persistence.config.ChartOfAccountEntity;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.ChartOfAccountRepository;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryLineEntity;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Journals that a person enters: capital, rent, salaries, GST that is paid. Only on accounts that allow it, so the
 * accounts of billing keep agreeing with invoices and payments. Never changed or deleted, only reversed.
 */
@Slf4j
@Service
public class ManualJournalService {

    static final String SOURCE_SYSTEM = "MANUAL";

    private final JournalEntryRepository journals;
    private final JournalEntryService journalService;
    private final ChartOfAccountRepository chartOfAccounts;
    private final CompanyRepository companies;
    private final PostingPeriodService postingPeriods;
    private final Clock ledgerClock;
    private final TransactionTemplate tx;

    public ManualJournalService(JournalEntryRepository journals, JournalEntryService journalService,
                                ChartOfAccountRepository chartOfAccounts, CompanyRepository companies,
                                PostingPeriodService postingPeriods, Clock ledgerClock, PlatformTransactionManager transactions) {
        this.journals = journals;
        this.journalService = journalService;
        this.chartOfAccounts = chartOfAccounts;
        this.companies = companies;
        this.postingPeriods = postingPeriods;
        this.ledgerClock = ledgerClock;
        this.tx = new TransactionTemplate(transactions);
    }

    /** @param created false when the same voucher had been entered before */
    public record Entered(JournalResponse journal, boolean created) {
    }

    /**
     * Safe to send twice: the voucher number is unique in the company, and the second call returns the first
     * journal. When both arrive at the same moment, the unique key stops one of them, which then looks again.
     */
    public Entered enter(ManualJournalRequest request, String by) {
        try {
            return tx.execute(s -> enterOrFind(request, by));
        } catch (DataIntegrityViolationException e) {
            return tx.execute(s -> enterOrFind(request, by));
        }
    }

    private Entered enterOrFind(ManualJournalRequest request, String by) {
        CompanyEntity company = companies.findByCompanyCode(request.companyCode())
                .orElseThrow(() -> new ResourceNotFoundException("Company " + request.companyCode() + " not found"));
        String voucher = request.voucherNumber().strip().toUpperCase(Locale.ROOT);
        String key = company.getCompanyCode() + ":" + SOURCE_SYSTEM + ":" + voucher;
        Optional<JournalEntryEntity> earlier = journals.findByIdempotencyKey(key);
        if (earlier.isPresent()) {
            if (!isSame(earlier.get(), request)) {
                throw new ConflictException("Voucher " + voucher + " is already journal " + earlier.get().getId()
                        + " with other content");
            }
            return new Entered(view(earlier.get()), false);
        }

        LocalDate today = LocalDate.now(ledgerClock);
        if (request.date().isAfter(today)) {
            throw new InvalidRequestException("date " + request.date() + " is in the future; today is " + today);
        }
        JournalEntryEntity journal = new JournalEntryEntity();
        journal.setEventType(AccountingEventType.MANUAL_JOURNAL);
        journal.setCompanyCode(company.getCompanyCode());
        journal.setCurrencyCode(company.getCurrencyCode());
        journal.setPostingDate(request.date().atStartOfDay());
        journal.setSourceSystem(SOURCE_SYSTEM);
        journal.setSourceTransactionId(voucher);
        journal.setIdempotencyKey(key);
        journal.setDescription(request.reason().strip());
        journal.setCreatedBy(by);
        addLines(journal, request, company);
        PostingPeriodEntity period = openPeriod(company.getCompanyCode(), request.date());
        journal.setFiscalYear(period.getFiscalYear());
        journal.setPostingPeriod(period.getPostingPeriod());
        journalService.save(journal);
        journals.flush();
        log.info("Journal {} of {} entered by {} with voucher {}", journal.getId(), journal.getTotalDebit(), by, voucher);
        return new Entered(view(journal), true);
    }

    private void addLines(JournalEntryEntity journal, ManualJournalRequest request, CompanyEntity company) {
        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;
        int position = 0;
        for (ManualJournalRequest.Line line : request.lines()) {
            position++;
            if ((line.debit() == null) == (line.credit() == null)) {
                throw new InvalidRequestException("Line " + position + " needs either a debit or a credit");
            }
            ChartOfAccountEntity account = usableAccount(line.accountCode(), company, request.date());
            JournalEntryLineEntity entry = new JournalEntryLineEntity();
            entry.setJournalEntryEntity(journal);
            entry.setSortOrder(position * 10);
            entry.setAccountCode(account.getAccountCode());
            entry.setAccountName(account.getAccountName());
            entry.setAccountCategory(account.getCategory());
            entry.setAccountSubCategory(account.getSubtype());
            entry.setEntryType(line.debit() != null ? EntryType.DEBIT : EntryType.CREDIT);
            entry.setAmount((line.debit() != null ? line.debit() : line.credit()).setScale(2));
            journal.getLines().add(entry);
            debit = debit.add(line.debit() != null ? entry.getAmount() : BigDecimal.ZERO);
            credit = credit.add(line.credit() != null ? entry.getAmount() : BigDecimal.ZERO);
        }
        if (debit.compareTo(credit) != 0) {
            throw new InvalidRequestException("Debit " + debit + " and credit " + credit + " are not equal");
        }
        journal.setTotalDebit(debit);
        journal.setTotalCredit(credit);
    }

    private ChartOfAccountEntity usableAccount(String code, CompanyEntity company, LocalDate date) {
        ChartOfAccountEntity account = chartOfAccounts.findByAccountCode(code)
                .orElseThrow(() -> new InvalidRequestException("Account " + code + " does not exist"));
        if (!account.isManualPosting()) {
            throw new ConflictException("Account " + code + " " + account.getAccountName()
                    + " cannot be used by hand. Billing books on it");
        }
        boolean ofCompany = account.getCompanyEntity() == null
                || account.getCompanyEntity().getCompanyId().equals(company.getCompanyId());
        boolean inUse = account.isActive()
                && (account.getEffectiveFrom() == null || !date.isBefore(account.getEffectiveFrom()))
                && (account.getEffectiveTo() == null || !date.isAfter(account.getEffectiveTo()));
        if (!ofCompany || !inUse) {
            throw new ConflictException("Account " + code + " is not in use for " + company.getCompanyCode() + " on " + date);
        }
        return account;
    }

    /**
     * Takes back a journal that was entered by hand, dated today. Its voucher number stays used. Safe to send twice.
     */
    @Transactional
    public JournalResponse reverse(Long journalId, String reason, String by) {
        JournalEntryEntity journal = journals.findByIdForUpdate(journalId).orElseThrow(() -> notFound(journalId));
        if (journal.getEventType() != AccountingEventType.MANUAL_JOURNAL || journal.getReversalOf() != null) {
            throw new ConflictException("Journal " + journalId + " was not entered by hand and cannot be reversed here");
        }
        if (!journal.isReversed()) {
            try {
                JournalEntryEntity reversal = journalService.reverse(journalId, by);
                reversal.setDescription(reason.strip());
                journals.flush();
            } catch (IllegalPostingRuleException e) {
                throw new ConflictException("The journal cannot be reversed today: " + e.getMessage());
            }
            log.info("Journal {} reversed by {}: {}", journalId, by, reason);
        }
        return view(journal);
    }

    /** Any journal, also the ones of billing. */
    @Transactional(readOnly = true)
    public JournalResponse get(Long journalId) {
        return view(journals.findById(journalId).orElseThrow(() -> notFound(journalId)));
    }

    private JournalResponse view(JournalEntryEntity journal) {
        Long reversalId = !journal.isReversed() ? null
                : journals.findByIdempotencyKey("REVERSAL:" + journal.getId()).map(JournalEntryEntity::getId).orElse(null);
        return JournalResponse.of(journal, reversalId);
    }

    private PostingPeriodEntity openPeriod(String companyCode, LocalDate date) {
        try {
            return postingPeriods.getRequiredOpenPeriod(companyCode, date);
        } catch (IllegalPostingRuleException e) {
            throw new ConflictException("The journal cannot be booked on " + date + ": " + e.getMessage());
        }
    }

    private static boolean isSame(JournalEntryEntity earlier, ManualJournalRequest request) {
        List<String> before = earlier.getLines().stream()
                .map(l -> l.getAccountCode() + l.getEntryType() + l.getAmount().setScale(2)).sorted().toList();
        List<String> now = request.lines().stream()
                .map(l -> l.accountCode() + (l.debit() != null ? EntryType.DEBIT + "" + l.debit().setScale(2)
                        : EntryType.CREDIT + "" + (l.credit() == null ? "" : l.credit().setScale(2)))).sorted().toList();
        return earlier.getPostingDate().toLocalDate().equals(request.date())
                && request.reason().strip().equals(earlier.getDescription()) && before.equals(now);
    }

    private static ResourceNotFoundException notFound(Long journalId) {
        return new ResourceNotFoundException("Journal " + journalId + " not found");
    }
}
