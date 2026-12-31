package com.atharva.erp_telecom.reports;

import com.atharva.erp_telecom.accounting.enums.AccountCategory;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Every account with its balance on a day. The two columns are equal, or a journal is broken. */
@Service
@RequiredArgsConstructor
public class TrialBalanceService {

    private final LedgerReader ledger;

    /** The balance is in the column of its side, and the other column is zero. */
    public record Row(String accountCode, String accountName, AccountCategory category, BigDecimal debit, BigDecimal credit) {
    }

    /** @param accounts without the ones whose balance is zero */
    public record TrialBalance(ReportHeader header, List<Row> accounts, BigDecimal totalDebit, BigDecimal totalCredit,
                               boolean balanced) {
    }

    /** @param asOf the day to look at, or null for today */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TrialBalance trialBalance(String companyCode, LocalDate asOf) {
        CompanyEntity company = ledger.company(companyCode);
        LocalDate day = ledger.dayOrToday(asOf);
        List<Row> rows = ledger.balances(company, null, day).stream()
                .map(a -> new Row(a.accountCode(), a.accountName(), a.category(),
                        a.balance().max(BigDecimal.ZERO), a.balance().negate().max(BigDecimal.ZERO))).toList();
        BigDecimal debit = LedgerReader.sum(rows.stream().map(Row::debit).toList());
        BigDecimal credit = LedgerReader.sum(rows.stream().map(Row::credit).toList());
        return new TrialBalance(ledger.header(company, null, day), rows, debit, credit, debit.compareTo(credit) == 0);
    }
}
