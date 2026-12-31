package com.atharva.erp_telecom.receivables;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Who owes money, and for how long. Worked out for any day: everything counts from its posting date, so the total
 * is the balance of 1100 Accounts Receivable on that day.
 */
@Service
@RequiredArgsConstructor
public class AgeingService {

    // One query, so that invoices and payments are read at the same moment.
    private static final String AGEING = """
            WITH open_invoice AS (
                SELECT i.finance_profile_id AS account, i.due_date, CAST(:asOf AS date) - i.due_date AS days_late,
                       i.total_amount
                       - (SELECT COALESCE(SUM(c.total_amount), 0) FROM credit_note c
                          WHERE c.invoice_id = i.invoice_id AND c.posting_date < :postedBefore)
                       - (SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocation a
                          WHERE a.invoice_id = i.invoice_id AND a.allocated_on < :postedBefore) AS open
                FROM invoice i
                WHERE i.finance_profile_id IS NOT NULL AND i.status = 'POSTED' AND i.posting_date < :postedBefore
            ), invoiced AS (
                SELECT account, SUM(open) AS open, MIN(due_date) AS oldest_due_date,
                       COALESCE(SUM(open) FILTER (WHERE days_late <= 0), 0) AS not_due,
                       COALESCE(SUM(open) FILTER (WHERE days_late BETWEEN 1 AND 30), 0) AS late_1_to_30,
                       COALESCE(SUM(open) FILTER (WHERE days_late BETWEEN 31 AND 60), 0) AS late_31_to_60,
                       COALESCE(SUM(open) FILTER (WHERE days_late BETWEEN 61 AND 90), 0) AS late_61_to_90,
                       COALESCE(SUM(open) FILTER (WHERE days_late > 90), 0) AS late_over_90
                FROM open_invoice
                WHERE open <> 0
                GROUP BY account
            ), money AS (
                SELECT account, SUM(unused) AS unused
                FROM (SELECT p.finance_profile_id AS account,
                             CASE WHEN p.reversed_on < :postedBefore THEN 0 ELSE p.amount END
                             - (SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocation a
                                WHERE a.payment_id = p.id AND a.allocated_on < :postedBefore) AS unused
                      FROM payment p
                      WHERE p.posting_date < :postedBefore) payment
                WHERE unused <> 0
                GROUP BY account
            )
            SELECT account, f.profile_code, f.company_code, f.currency_code,
                   CASE b.entity_type WHEN 'ENTERPRISE' THEN b.legal_name ELSE CONCAT_WS(' ', b.first_name, b.last_name) END AS customer,
                   COALESCE(i.open, 0) - COALESCE(m.unused, 0) AS owes, COALESCE(m.unused, 0) AS unused, i.oldest_due_date,
                   COALESCE(i.not_due, 0) AS not_due, COALESCE(i.late_1_to_30, 0) AS late_1_to_30,
                   COALESCE(i.late_31_to_60, 0) AS late_31_to_60, COALESCE(i.late_61_to_90, 0) AS late_61_to_90,
                   COALESCE(i.late_over_90, 0) AS late_over_90
            FROM invoiced i
            FULL JOIN money m USING (account)
            JOIN finance_profile f ON f.finance_profile_id = account
            JOIN business_entity b ON b.business_entity_id = f.business_entity_id
            ORDER BY i.oldest_due_date NULLS LAST, account
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock ledgerClock;

    /** Open amounts by the number of days after the due date. */
    public record Late(BigDecimal notDue, BigDecimal days1To30, BigDecimal days31To60, BigDecimal days61To90,
                       BigDecimal over90) {

        Late plus(Late o) {
            return new Late(notDue.add(o.notDue), days1To30.add(o.days1To30), days31To60.add(o.days31To60),
                    days61To90.add(o.days61To90), over90.add(o.over90));
        }
    }

    /**
     * @param owes          open invoices minus unused money; negative when the customer has paid too much
     * @param oldestDueDate of the open invoices, or null when there is only unused money
     */
    public record Account(long billingAccountId, String accountNumber, String customer, String companyCode,
                          String currencyCode, BigDecimal owes, Late invoices, BigDecimal unusedMoney,
                          LocalDate oldestDueDate) {
    }

    public record Total(String companyCode, String currencyCode, BigDecimal owes, Late invoices, BigDecimal unusedMoney) {

        Total plus(Total o) {
            return new Total(companyCode, currencyCode, owes.add(o.owes), invoices.plus(o.invoices), unusedMoney.add(o.unusedMoney));
        }
    }

    /** @param accounts the ones with an open invoice or unused money, the oldest due date first */
    public record Ageing(LocalDate asOf, List<Total> totals, List<Account> accounts) {
    }

    /** @param asOf the day to look at, or null for today */
    @Transactional(readOnly = true)
    public Ageing ageing(LocalDate asOf) {
        LocalDate day = asOf == null ? LocalDate.now(ledgerClock) : asOf;
        MapSqlParameterSource params = new MapSqlParameterSource("asOf", day)
                .addValue("postedBefore", day.plusDays(1).atStartOfDay());
        List<Account> accounts = jdbc.query(AGEING, params, (rs, n) -> new Account(rs.getLong("account"),
                rs.getString("profile_code"), rs.getString("customer"), rs.getString("company_code"),
                rs.getString("currency_code"), rs.getBigDecimal("owes"),
                new Late(rs.getBigDecimal("not_due"), rs.getBigDecimal("late_1_to_30"), rs.getBigDecimal("late_31_to_60"),
                        rs.getBigDecimal("late_61_to_90"), rs.getBigDecimal("late_over_90")),
                rs.getBigDecimal("unused"), rs.getObject("oldest_due_date", LocalDate.class)));
        // Amounts of different currencies or companies are never added up.
        Map<String, Total> totals = accounts.stream()
                .map(a -> new Total(a.companyCode(), a.currencyCode(), a.owes(), a.invoices(), a.unusedMoney()))
                .collect(Collectors.toMap(t -> t.companyCode() + ":" + t.currencyCode(), t -> t, Total::plus, TreeMap::new));
        return new Ageing(day, List.copyOf(totals.values()), accounts);
    }
}
