package com.atharva.erp_telecom.reports;

import com.atharva.erp_telecom.accounting.enums.AccountCategory;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Adds up journal lines for the financial reports. Nothing is stored: a report is always what the ledger says at
 * the moment somebody asks. Reports that need more than one query must run them in one REPEATABLE READ transaction.
 */
@Component
@RequiredArgsConstructor
class LedgerReader {

    /** Every report takes its journals from here, so that they all count the same ones. */
    static final String JOURNALS = """
            journal_entries j
            WHERE j.company_code = :company AND j.currency_code = :currency
              AND j.posting_date < :before AND (CAST(:from AS date) IS NULL OR j.posting_date >= :from)
            """;

    private static final String BALANCES = """
            SELECT l.account_code, COALESCE(c.account_name, MAX(l.account_name)) AS account_name, l.account_category,
                   SUM(CASE l.entry_type WHEN 'DEBIT' THEN l.amount ELSE -l.amount END) AS balance
            FROM (SELECT j.id FROM %s) j
            JOIN journal_entry_lines l ON l.journal_entry_id = j.id
            LEFT JOIN chart_of_accounts c ON c.account_code = l.account_code
            GROUP BY l.account_code, c.account_name, l.account_category
            HAVING SUM(CASE l.entry_type WHEN 'DEBIT' THEN l.amount ELSE -l.amount END) <> 0
            ORDER BY l.account_code, l.account_category
            """.formatted(JOURNALS);

    private static final String OPEN_PERIODS = """
            SELECT p.fiscal_year || '-' || p.posting_period
            FROM posting_periods p JOIN companies c ON c.company_id = p.company_id
            WHERE c.company_code = :company AND p.status <> 'LOCKED'
              AND p.period_start < :before AND (CAST(:from AS date) IS NULL OR p.period_end >= :from)
            ORDER BY p.period_start
            """;

    private static final String LAST_DAY_HAS_PERIOD = """
            SELECT EXISTS (SELECT 1 FROM posting_periods p JOIN companies c ON c.company_id = p.company_id
                           WHERE c.company_code = :company AND p.period_start < :before AND p.period_end >= :to)
            """;

    private static final String OTHER_CURRENCIES = """
            SELECT COUNT(*) FROM journal_entries j
            WHERE j.company_code = :company AND j.currency_code <> :currency
              AND j.posting_date < :before AND (CAST(:from AS date) IS NULL OR j.posting_date >= :from)
            """;

    private final CompanyRepository companies;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock ledgerClock;

    /** @param balance debit minus credit, never zero */
    record AccountBalance(String accountCode, String accountName, AccountCategory category, BigDecimal balance) {
    }

    CompanyEntity company(String companyCode) {
        return companies.findByCompanyCode(companyCode)
                .orElseThrow(() -> new ResourceNotFoundException("Company " + companyCode + " not found"));
    }

    LocalDate dayOrToday(LocalDate day) {
        return day == null ? LocalDate.now(ledgerClock) : day;
    }

    /** First day of the financial year that a day is in. */
    static LocalDate yearStart(CompanyEntity company, LocalDate day) {
        LocalDate start = LocalDate.of(day.getYear(), company.getFiscalYearStartMonth(), 1);
        return start.isAfter(day) ? start.minusYears(1) : start;
    }

    /** @param from first day, or null for everything until the last day */
    List<AccountBalance> balances(CompanyEntity company, LocalDate from, LocalDate to) {
        return jdbc.query(BALANCES, parameters(company, from, to), (rs, n) -> new AccountBalance(
                rs.getString("account_code"), rs.getString("account_name"),
                AccountCategory.valueOf(rs.getString("account_category")), rs.getBigDecimal("balance")));
    }

    ReportHeader header(CompanyEntity company, LocalDate from, LocalDate to) {
        if (from != null && from.isAfter(to)) {
            throw new InvalidRequestException("from " + from + " is after to " + to);
        }
        MapSqlParameterSource params = parameters(company, from, to);
        List<String> open = jdbc.queryForList(OPEN_PERIODS, params, String.class);
        // Without a posting period for the last day, that month was never closed either.
        boolean finished = open.isEmpty() && jdbc.queryForObject(LAST_DAY_HAS_PERIOD, params, Boolean.class);
        return new ReportHeader(company.getCompanyCode(), company.getCompanyName(), company.getCurrencyCode(), from, to,
                finished ? ReportHeader.Status.FINAL : ReportHeader.Status.PROVISIONAL, open,
                jdbc.queryForObject(OTHER_CURRENCIES, params, Long.class));
    }

    static MapSqlParameterSource parameters(CompanyEntity company, LocalDate from, LocalDate to) {
        return new MapSqlParameterSource("company", company.getCompanyCode())
                .addValue("currency", company.getCurrencyCode())
                .addValue("from", from, java.sql.Types.DATE).addValue("to", to)
                .addValue("before", to.plusDays(1).atStartOfDay());
    }

    static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
