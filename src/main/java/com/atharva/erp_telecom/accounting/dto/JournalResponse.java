package com.atharva.erp_telecom.accounting.dto;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.enums.EntryType;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * @param source       what the journal was made for: a voucher, invoice or payment number
 * @param reversalOf   the journal that this one takes back, or null
 * @param reversalId   the journal that takes this one back, or null
 */
public record JournalResponse(Long id, String companyCode, String currencyCode, AccountingEventType event, LocalDate date,
                              String source, String description, String billingAccountId, BigDecimal total, List<Line> lines,
                              Long reversalOf, Long reversalId, LocalDateTime createdOn, String createdBy) {

    public record Line(String accountCode, String accountName, BigDecimal debit, BigDecimal credit) {
    }

    public static JournalResponse of(JournalEntryEntity j, Long reversalId) {
        List<Line> lines = j.getLines().stream().map(l -> {
            boolean debit = l.getEntryType() == EntryType.DEBIT;
            return new Line(l.getAccountCode(), l.getAccountName(), debit ? l.getAmount() : null, debit ? null : l.getAmount());
        }).toList();
        return new JournalResponse(j.getId(), j.getCompanyCode(), j.getCurrencyCode(), j.getEventType(),
                j.getPostingDate().toLocalDate(), j.getSourceTransactionId(), j.getDescription(), j.getFinanceProfileId(),
                j.getTotalDebit(), lines, j.getReversalOf(), reversalId, j.getCreatedOn(), j.getCreatedBy());
    }
}
