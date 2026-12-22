package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryLineEntity;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.enums.EntryType;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class JournalEntryService {

    private final JournalEntryRepository journalEntryRepository;
    private final PostingPeriodService postingPeriodService;
    private final Clock ledgerClock;

    @Autowired
    public JournalEntryService(JournalEntryRepository journalEntryRepository, PostingPeriodService postingPeriodService,
                               Clock ledgerClock) {
        this.journalEntryRepository = journalEntryRepository;
        this.postingPeriodService = postingPeriodService;
        this.ledgerClock = ledgerClock;
    }

    /**
     * Save a fully constructed Journal Entry.
     * The PostingEngine will create the JE object, and this method will:
     *  - validate it
     *  - ensure it is balanced
     *  - persist the JE and lines
     */
    @Transactional
    public JournalEntryEntity save(JournalEntryEntity je) {

        validateBalanced(je);

        // Mark JE as balanced
        je.setBalanced(true);

        return journalEntryRepository.save(je);
    }

    /**
     * Fetch one JE by ID
     */
    public JournalEntryEntity getById(Long id) {
        return journalEntryRepository.findById(id)
                .orElseThrow(() ->
                        new IllegalArgumentException("Journal Entry not found: " + id)
                );
    }

    /**
     * Fetch JE by source transaction
     */
    public List<JournalEntryEntity> getBySource(Long transactionId, String transactionType) {
        return journalEntryRepository.findBySourceTransactionIdAndEventType(
                transactionId.toString(), AccountingEventType.valueOf(transactionType)
        );
    }

    /**
     * Fetch all entries for a company in a date range
     */
//    public List<JournalEntryEntity> findByCompanyAndDate(
//            Long companyId, LocalDate from, LocalDate to) {
//
//        return journalEntryRepository
//                .findByCompanyIdAndPostingDateBetween(companyId, from, to);
//    }

    /**
     * Reverse an existing JE by generating a new reversed document, dated today. Like any other journal it
     * needs an open period: throws IllegalPostingRuleException when today's is closed or not configured.
     */
    @Transactional
    public JournalEntryEntity reverse(Long jeId, String reversedBy) {

        JournalEntryEntity original = getById(jeId);

        if (original.isReversed()) {
            throw new IllegalStateException("JE already reversed: " + jeId);
        }

        LocalDateTime today = LocalDateTime.now(ledgerClock).truncatedTo(ChronoUnit.SECONDS);
        PostingPeriodEntity period =
                postingPeriodService.getRequiredOpenPeriod(original.getCompanyCode(), today.toLocalDate());

        JournalEntryEntity reversal = new JournalEntryEntity();

        reversal.setCompanyCode(original.getCompanyCode());
        reversal.setEventType(original.getEventType());
        reversal.setPostingRuleId(original.getPostingRuleId());
        reversal.setPostingDate(today);
        reversal.setFiscalYear(period.getFiscalYear());
        reversal.setPostingPeriod(period.getPostingPeriod());
        reversal.setCreatedBy(reversedBy);
        reversal.setLedger(original.getLedger());

        reversal.setSourceTransactionId(original.getSourceTransactionId());
        reversal.setSourceSystem(original.getSourceSystem());
        // Same billing account, so the reversal also cancels out in that account's balance.
        reversal.setFinanceProfileId(original.getFinanceProfileId());

        reversal.setReversalOf(original.getId());
        // At most one reversal per journal, even if two requests race past the isReversed() check.
        reversal.setIdempotencyKey("REVERSAL:" + original.getId());
        reversal.setPosted(true);
        reversal.setBalanced(true);
        reversal.setCurrencyCode(original.getCurrencyCode());

        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;

        for (JournalEntryLineEntity line : original.getLines()) {
            JournalEntryLineEntity revLine = new JournalEntryLineEntity();

            revLine.setJournalEntryEntity(reversal);
            revLine.setAccountCode(line.getAccountCode());
            revLine.setAccountName(line.getAccountName());
            revLine.setSortOrder(line.getSortOrder());
            revLine.setAccountCategory(line.getAccountCategory());
            revLine.setAccountSubCategory(line.getAccountSubCategory());

            // Flip entry type
            if (line.getEntryType() == EntryType.DEBIT) {
                revLine.setEntryType(EntryType.CREDIT);
                revLine.setAmount(line.getAmount());
                credit = credit.add(line.getAmount());
            } else {
                revLine.setEntryType(EntryType.DEBIT);
                revLine.setAmount(line.getAmount());
                debit = debit.add(line.getAmount());
            }

            reversal.getLines().add(revLine);
        }

        reversal.setTotalDebit(debit);
        reversal.setTotalCredit(credit);

        // Mark original reversed
        original.setReversed(true);
        journalEntryRepository.save(original);

        // Save reversal
        return journalEntryRepository.save(reversal);
    }


    /**
     * Validates if JE is balanced (DR==CR)
     */
    private void validateBalanced(JournalEntryEntity je) {
        BigDecimal dr = je.getTotalDebit();
        BigDecimal cr = je.getTotalCredit();

        if (dr == null || cr == null) {
            throw new IllegalArgumentException("Journal Entry missing totals");
        }

        if (dr.compareTo(cr) != 0) {
            throw new IllegalArgumentException(
                    "Unbalanced Journal Entry: Debit=" + dr + ", Credit=" + cr
            );
        }
    }
}
