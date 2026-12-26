package com.atharva.erp_telecom.reports;

import com.atharva.erp_telecom.accounting.enums.AccountCategory;
import com.atharva.erp_telecom.billing.BillingAccountService;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.reports.LedgerReader.AccountBalance;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What the company owns and owes on a day.
 *
 * <ul>
 *   <li>1100 Accounts Receivable is split by customer. Who owes money is an asset; who has paid too much is a
 *       liability. One net amount would hide both.</li>
 *   <li>The results of this and of earlier years are calculated. No journal closes a year.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class BalanceSheetService {

    private static final String CUSTOMERS = """
            SELECT COALESCE(SUM(balance) FILTER (WHERE balance > 0), 0) AS owed,
                   COALESCE(-SUM(balance) FILTER (WHERE balance < 0), 0) AS unused
            FROM (SELECT SUM(CASE l.entry_type WHEN 'DEBIT' THEN l.amount ELSE -l.amount END) AS balance
                  FROM (SELECT j.id, j.finance_profile_id FROM %s) j
                  JOIN journal_entry_lines l ON l.journal_entry_id = j.id
                  WHERE l.account_code = :receivables
                  GROUP BY j.finance_profile_id) customer
            """.formatted(LedgerReader.JOURNALS);

    private final LedgerReader ledger;
    private final NamedParameterJdbcTemplate jdbc;

    /** @param accountCode null for a calculated result */
    public record Row(String accountCode, String name, BigDecimal amount) {
    }

    public record BalanceSheet(ReportHeader header, List<Row> assets, List<Row> liabilities, List<Row> equity,
                               BigDecimal totalAssets, BigDecimal totalLiabilities, BigDecimal totalEquity,
                               BigDecimal totalLiabilitiesAndEquity, boolean balanced, String note) {
    }

    private record Customers(BigDecimal owed, BigDecimal unused) {
    }

    /** @param asOf the day to look at, or null for today */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BalanceSheet balanceSheet(String companyCode, LocalDate asOf) {
        CompanyEntity company = ledger.company(companyCode);
        LocalDate day = ledger.dayOrToday(asOf);
        LocalDate yearStart = LedgerReader.yearStart(company, day);
        List<AccountBalance> balances = ledger.balances(company, null, day);
        Customers customers = customers(company, day);

        List<Row> assets = new ArrayList<>();
        List<Row> liabilities = new ArrayList<>();
        List<Row> equity = new ArrayList<>();
        addUnlessZero(assets, BillingAccountService.RECEIVABLES_ACCOUNT, "Customers owe", customers.owed());
        addUnlessZero(liabilities, BillingAccountService.RECEIVABLES_ACCOUNT, "Customers' unused money", customers.unused());
        for (AccountBalance a : balances) {
            if (a.accountCode().equals(BillingAccountService.RECEIVABLES_ACCOUNT)) {
                continue;
            }
            switch (a.category()) {
                case ASSET -> assets.add(new Row(a.accountCode(), a.accountName(), a.balance()));
                case LIABILITY -> liabilities.add(new Row(a.accountCode(), a.accountName(), a.balance().negate()));
                case EQUITY -> equity.add(new Row(a.accountCode(), a.accountName(), a.balance().negate()));
                case REVENUE, EXPENSE -> { /* in the results below */ }
            }
        }
        assets.sort(Comparator.comparing(Row::accountCode));
        BigDecimal allResults = result(balances);
        BigDecimal thisYear = result(ledger.balances(company, yearStart, day));
        addUnlessZero(equity, null, "Result of earlier years", allResults.subtract(thisYear));
        equity.add(new Row(null, "Result of this year since " + yearStart, thisYear));

        BigDecimal totalAssets = total(assets);
        BigDecimal totalLiabilities = total(liabilities);
        BigDecimal totalEquity = total(equity);
        BigDecimal otherSide = totalLiabilities.add(totalEquity);
        return new BalanceSheet(ledger.header(company, null, day), assets, liabilities, equity, totalAssets, totalLiabilities,
                totalEquity, otherSide, totalAssets.compareTo(otherSide) == 0, ProfitAndLossService.REVENUE_NOTE);
    }

    private Customers customers(CompanyEntity company, LocalDate day) {
        MapSqlParameterSource params = LedgerReader.parameters(company, null, day)
                .addValue("receivables", BillingAccountService.RECEIVABLES_ACCOUNT);
        return jdbc.queryForObject(CUSTOMERS, params,
                (rs, n) -> new Customers(rs.getBigDecimal("owed"), rs.getBigDecimal("unused")));
    }

    /** Revenue minus expenses. */
    private static BigDecimal result(List<AccountBalance> balances) {
        return LedgerReader.sum(balances.stream()
                .filter(a -> a.category() == AccountCategory.REVENUE || a.category() == AccountCategory.EXPENSE)
                .map(a -> a.balance().negate()).toList());
    }

    private static void addUnlessZero(List<Row> rows, String accountCode, String name, BigDecimal amount) {
        if (amount.signum() != 0) {
            rows.add(new Row(accountCode, name, amount));
        }
    }

    private static BigDecimal total(List<Row> rows) {
        return LedgerReader.sum(rows.stream().map(Row::amount).toList());
    }
}
