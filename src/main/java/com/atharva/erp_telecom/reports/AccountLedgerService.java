package com.atharva.erp_telecom.reports;

import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.enums.NormalBalance;
import com.atharva.erp_telecom.accounting.persistence.config.ChartOfAccountEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.ChartOfAccountRepository;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Every line of one account between two days, so that a number in a report can be followed to its journals. */
@Service
@RequiredArgsConstructor
public class AccountLedgerService {

    static final int MAX_PAGE_SIZE = 1000;

    private static final String TOTALS = """
            SELECT COUNT(*) FILTER (WHERE j.posting_date >= :from) AS lines,
                   COALESCE(SUM(l.amount) FILTER (WHERE j.posting_date < :from AND l.entry_type = 'DEBIT'), 0)
                   - COALESCE(SUM(l.amount) FILTER (WHERE j.posting_date < :from AND l.entry_type = 'CREDIT'), 0) AS opening,
                   COALESCE(SUM(l.amount) FILTER (WHERE j.posting_date >= :from AND l.entry_type = 'DEBIT'), 0) AS debit,
                   COALESCE(SUM(l.amount) FILTER (WHERE j.posting_date >= :from AND l.entry_type = 'CREDIT'), 0) AS credit
            FROM (SELECT j.id, j.posting_date
                  FROM journal_entries j
                  WHERE j.company_code = :company AND j.currency_code = :currency AND j.posting_date < :before) j
            JOIN journal_entry_lines l ON l.journal_entry_id = j.id
            WHERE l.account_code = :account
            """;

    // The running sum is made before the page is cut out, so every page starts with the right balance.
    private static final String LINES = """
            SELECT * FROM (
                SELECT j.id AS journal_id, CAST(j.posting_date AS date) AS day, j.event_type, j.source_transaction_id, j.description,
                       j.finance_profile_id, j.reversal_of, j.reversed, l.entry_type, l.amount, l.id AS line_id, l.sort_order,
                       SUM(CASE l.entry_type WHEN 'DEBIT' THEN l.amount ELSE -l.amount END)
                           OVER (ORDER BY j.posting_date, j.id, l.sort_order, l.id ROWS UNBOUNDED PRECEDING) AS moved,
                       ROW_NUMBER() OVER (ORDER BY j.posting_date, j.id, l.sort_order, l.id) AS position
                FROM (SELECT j.* FROM %s) j
                JOIN journal_entry_lines l ON l.journal_entry_id = j.id
                WHERE l.account_code = :account
            ) line
            WHERE position > :skip AND position <= :skip + :size
            ORDER BY position
            """.formatted(LedgerReader.JOURNALS);

    private final LedgerReader ledger;
    private final ChartOfAccountRepository chartOfAccounts;
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * @param source     what the journal was made for, such as an invoice or payment number
     * @param reversalOf the journal that this one takes back, or null
     * @param reversed   whether a later journal takes this one back
     * @param balance    after this line
     */
    public record Line(LocalDate date, long journalId, AccountingEventType event, String source, String description,
                       String billingAccountId, Long reversalOf, boolean reversed, BigDecimal debit, BigDecimal credit, BigDecimal balance) {
    }

    /** @param normalBalance the side on which a balance is positive */
    public record AccountLedger(ReportHeader header, String accountCode, String accountName, NormalBalance normalBalance,
                                BigDecimal openingBalance, BigDecimal totalDebit, BigDecimal totalCredit,
                                BigDecimal closingBalance, long totalLines, int page, int size, List<Line> lines) {
    }

    /**
     * @param from first day, or null for the start of the financial year
     * @param to   last day, or null for today
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AccountLedger ledger(String companyCode, String accountCode, LocalDate from, LocalDate to, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidRequestException("page starts at 0 and size is from 1 to " + MAX_PAGE_SIZE);
        }
        CompanyEntity company = ledger.company(companyCode);
        ChartOfAccountEntity account = chartOfAccounts.findByAccountCode(accountCode)
                .orElseThrow(() -> new ResourceNotFoundException("Account " + accountCode + " not found"));
        LocalDate lastDay = ledger.dayOrToday(to);
        LocalDate firstDay = from == null ? LedgerReader.yearStart(company, lastDay) : from;
        ReportHeader header = ledger.header(company, firstDay, lastDay);

        MapSqlParameterSource params = LedgerReader.parameters(company, firstDay, lastDay)
                .addValue("account", accountCode).addValue("skip", (long) page * size).addValue("size", size);
        boolean debitSide = account.getNormalBalance() == NormalBalance.DEBIT;
        return jdbc.queryForObject(TOTALS, params, (total, n) -> {
            BigDecimal opening = total.getBigDecimal("opening");
            BigDecimal debit = total.getBigDecimal("debit");
            BigDecimal credit = total.getBigDecimal("credit");
            List<Line> lines = jdbc.query(LINES, params, (rs, row) -> {
                boolean isDebit = "DEBIT".equals(rs.getString("entry_type"));
                BigDecimal amount = rs.getBigDecimal("amount");
                return new Line(rs.getObject("day", LocalDate.class), rs.getLong("journal_id"),
                        AccountingEventType.valueOf(rs.getString("event_type")), rs.getString("source_transaction_id"),
                        rs.getString("description"), rs.getString("finance_profile_id"), rs.getObject("reversal_of", Long.class), rs.getBoolean("reversed"),
                        isDebit ? amount : BigDecimal.ZERO, isDebit ? BigDecimal.ZERO : amount,
                        onSide(debitSide, opening.add(rs.getBigDecimal("moved"))));
            });
            return new AccountLedger(header, accountCode, account.getAccountName(), account.getNormalBalance(),
                    onSide(debitSide, opening), debit, credit, onSide(debitSide, opening.add(debit).subtract(credit)),
                    total.getLong("lines"), page, size, lines);
        });
    }

    private static BigDecimal onSide(boolean debitSide, BigDecimal debitMinusCredit) {
        return debitSide ? debitMinusCredit : debitMinusCredit.negate();
    }
}
