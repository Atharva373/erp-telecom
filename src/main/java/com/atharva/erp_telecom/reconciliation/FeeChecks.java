package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks C10 and C11, for the fees of slice 7, and C16, for the month in which they are revenue. C10 works out in SQL what every subscription should have been charged
 * and does not use FeeCalculator, so a mistake there is found here. C11 compares the two fee revenue accounts with
 * the earned fees, like C9 does for usage. C16 works out in SQL what every subscription earned up to the last month
 * end, and does not use EarnedFeeCalculator.
 */
@Component
@RequiredArgsConstructor
public class FeeChecks {

    // cycle: every bill cycle of a subscription up to the last one that should be billed by now, with the days in
    // service. A subscription entered after a cycle was billed is not late yet; its days are on the next invoice.
    // Days that are worth less than half a paisa are never charged.
    // fee_line: every fee line, with the bill cycle that its first day is in.
    private static final String C10 = """
            WITH subscription AS (
                SELECT c.contract_id, c.contract_number, c.finance_profile_id, c.contract_start_date AS first_day,
                       LEAST(COALESCE(c.contract_end_date, due.last_billed_day), due.last_billed_day) AS last_day,
                       COALESCE(f.bill_cycle_day, 1) AS bill_day,
                       COALESCE(p.recurring_charge, 0) AS monthly_fee, COALESCE(p.one_off_charge, 0) AS one_off_fee
                FROM contracts c
                JOIN charge_plan p ON p.charge_plan_id = c.charge_plan_id
                JOIN finance_profile f ON f.finance_profile_id = c.finance_profile_id
                JOIN unnest(CAST(:accounts AS bigint[]), CAST(:lastBilledDays AS date[])) AS due(account_id, last_billed_day)
                  ON due.account_id = c.finance_profile_id
                WHERE c.contract_status IN ('ACTIVE', 'TERMINATED')
                  AND c.contract_start_date <= due.last_billed_day AND CAST(c.created_on AS date) <= due.last_billed_day
            ), fee_line AS (
                SELECT l.*, i.invoice_number, i.finance_profile_id AS invoice_account, c.contract_number,
                       c.finance_profile_id AS account, c.contract_start_date, c.contract_end_date,
                       CASE l.fee_type WHEN 'MONTHLY' THEN p.recurring_charge ELSE p.one_off_charge END AS plan_fee,
                       cycle.first_day AS cycle_first, cycle.next_first AS cycle_next,
                       LAG(l.last_day) OVER (PARTITION BY l.contract_id, l.fee_type ORDER BY l.first_day) AS line_before
                FROM invoice_items l
                JOIN invoice i ON i.invoice_id = l.invoice_id
                LEFT JOIN contracts c ON c.contract_id = l.contract_id
                LEFT JOIN charge_plan p ON p.charge_plan_id = c.charge_plan_id
                LEFT JOIN finance_profile f ON f.finance_profile_id = c.finance_profile_id
                LEFT JOIN LATERAL (%1$s) cycle ON l.first_day >= cycle.first_day AND l.first_day < cycle.next_first
                WHERE l.fee_type IS NOT NULL AND i.cycle_end <= :asOf
            ), cycle AS (
                SELECT s.*, LEAST(s.last_day, cycle.next_first - 1) - GREATEST(s.first_day, cycle.first_day) + 1 AS days,
                       cycle.next_first - cycle.first_day AS cycle_days, charged.days AS charged_days, charged.amount
                FROM subscription s
                JOIN LATERAL (%2$s) cycle ON cycle.first_day <= s.last_day AND cycle.next_first > s.first_day
                CROSS JOIN LATERAL (
                    SELECT COALESCE(SUM(l.last_day - l.first_day + 1), 0) AS days, COALESCE(SUM(l.base_amount), 0) AS amount
                    FROM fee_line l
                    WHERE l.contract_id = s.contract_id AND l.fee_type = 'MONTHLY'
                      AND l.first_day >= cycle.first_day AND l.first_day < cycle.next_first
                ) charged
                WHERE s.monthly_fee > 0
            )
            SELECT * FROM (
                SELECT 'subscription:' || contract_number AS record_ref, finance_profile_id::text AS billing_account,
                       SUM(ROUND(monthly_fee * days / cycle_days, 2)) AS expected, SUM(amount) AS actual,
                       SUM(days - charged_days) || ' day(s) in service up to ' || last_day || ' have no monthly fee' AS message
                FROM cycle
                WHERE charged_days < days AND ROUND(monthly_fee * (days - charged_days) / cycle_days, 2) > 0
                GROUP BY contract_number, finance_profile_id, last_day
                UNION ALL
                SELECT 'subscription:' || s.contract_number || ':one-off', s.finance_profile_id::text, s.one_off_fee, 0,
                       'The one-off fee is not on any invoice'
                FROM subscription s
                WHERE s.one_off_fee > 0
                  AND NOT EXISTS (SELECT 1 FROM fee_line l WHERE l.contract_id = s.contract_id AND l.fee_type = 'ONE_OFF')
                UNION ALL
                SELECT 'invoice-line:' || l.invoice_item_number, l.invoice_account::text, wanted.amount, l.base_amount,
                       CASE WHEN l.contract_number IS NULL THEN 'Fee of a subscription that does not exist'
                            WHEN l.account IS DISTINCT FROM l.invoice_account
                                THEN 'Fee of ' || l.contract_number || ' is on an invoice of another billing account'
                            WHEN l.fee_type = 'ONE_OFF' AND l.line_before IS NOT NULL
                                THEN 'One-off fee of ' || l.contract_number || ' is charged again'
                            WHEN l.line_before >= l.first_day
                                THEN 'Days up to ' || l.line_before || ' of ' || l.contract_number || ' are charged twice'
                            WHEN l.first_day < l.contract_start_date OR l.last_day > l.contract_end_date
                                THEN 'Charges days on which ' || l.contract_number || ' was not in service'
                            WHEN l.last_day < l.first_day OR l.last_day >= l.cycle_next
                                THEN 'Days ' || l.first_day || ' to ' || l.last_day || ' are not in one bill cycle'
                            WHEN wanted.amount IS DISTINCT FROM l.base_amount
                                THEN 'Not the amount of the plan for ' || l.first_day || ' to ' || l.last_day
                       END
                FROM fee_line l
                CROSS JOIN LATERAL (
                    SELECT CASE WHEN l.fee_type = 'ONE_OFF' THEN l.plan_fee
                                ELSE ROUND(l.plan_fee * (l.last_day - l.first_day + 1) / (l.cycle_next - l.cycle_first), 2)
                           END AS amount
                ) wanted
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """.formatted(cycles("f.bill_cycle_day", "l.first_day", "l.first_day"),
                    cycles("s.bill_day", "s.first_day", "s.last_day"));

    private static final String C11 = """
            WITH ledger AS (
                SELECT COALESCE(j.finance_profile_id, 'none') AS account, l.account_code,
                       SUM(CASE WHEN l.entry_type = 'CREDIT' THEN l.amount ELSE -l.amount END) AS balance
                FROM journal_entry_lines l
                JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code IN ('4200', '4300') AND j.posting_date < :postedBefore
                GROUP BY 1, 2
            ), earned AS (
                SELECT e.finance_profile_id::text AS account,
                       CASE e.fee_type WHEN 'MONTHLY' THEN '4200' ELSE '4300' END AS account_code,
                       SUM(e.amount) AS total
                FROM earned_fee e
                WHERE e.posting_date < :postedBefore
                GROUP BY 1, 2
            )
            SELECT 'account:' || account || ':' || account_code AS record_ref, NULLIF(account, 'none') AS billing_account,
                   COALESCE(v.total, 0) AS expected, COALESCE(l.balance, 0) AS actual,
                   'Balance of ' || account_code || CASE account_code WHEN '4200' THEN ' Subscription Revenue is not the earned monthly'
                       ELSE ' One-off Fee Revenue is not the earned one-off' END || ' fees' AS message
            FROM ledger l FULL JOIN earned v USING (account, account_code)
            WHERE COALESCE(v.total, 0) <> COALESCE(l.balance, 0)
            ORDER BY record_ref
            """;

    // service: the days of every subscription up to the last month end that should be booked by now.
    // Fees that were invoiced before slice 10 have one row for the whole invoice line. While such a row is longer
    // than the month end, it cannot be compared; the second part still compares it with its line.
    private static final String C16 = """
            WITH service AS (
                SELECT c.contract_id, c.contract_start_date AS first_day,
                       LEAST(COALESCE(c.contract_end_date, CAST(:monthEnd AS date)), CAST(:monthEnd AS date)) AS last_day, f.bill_cycle_day AS bill_day,
                       COALESCE(p.recurring_charge, 0) AS monthly_fee, COALESCE(p.one_off_charge, 0) AS one_off_fee
                FROM contracts c
                JOIN charge_plan p ON p.charge_plan_id = c.charge_plan_id
                JOIN finance_profile f ON f.finance_profile_id = c.finance_profile_id
                WHERE c.contract_status IN ('ACTIVE', 'TERMINATED') AND f.bill_cycle_day IS NOT NULL
                  AND c.contract_start_date <= CAST(:monthEnd AS date)
            ), earned AS (
                SELECT s.contract_id, 'MONTHLY' AS fee_type, SUM(ROUND(s.monthly_fee
                           * (LEAST(s.last_day, cycle.next_first - 1) - GREATEST(s.first_day, cycle.first_day) + 1)
                           / (cycle.next_first - cycle.first_day), 2)) AS total
                FROM service s
                JOIN LATERAL (%s) cycle ON cycle.first_day <= s.last_day AND cycle.next_first > s.first_day
                GROUP BY s.contract_id
                UNION ALL
                SELECT contract_id, 'ONE_OFF', one_off_fee FROM service
            ), booked AS (
                SELECT contract_id, fee_type, SUM(amount) AS total, MAX(last_day) AS last_day
                FROM earned_fee WHERE first_day <= CAST(:monthEnd AS date)
                GROUP BY contract_id, fee_type
            )
            SELECT 'subscription:' || COALESCE(c.contract_number, contract_id::text) || ':earned:' || fee_type AS record_ref,
                   c.finance_profile_id::text AS billing_account, COALESCE(e.total, 0) AS expected, COALESCE(b.total, 0) AS actual,
                   CASE WHEN COALESCE(b.total, 0) < COALESCE(e.total, 0) THEN 'Fees earned up to ' || CAST(:monthEnd AS date) || ' are not all booked as revenue'
                        ELSE 'More fees are booked as revenue than were earned up to ' || CAST(:monthEnd AS date) END AS message
            FROM earned e FULL JOIN booked b USING (contract_id, fee_type)
            LEFT JOIN contracts c USING (contract_id)
            WHERE COALESCE(e.total, 0) <> COALESCE(b.total, 0) AND (b.last_day IS NULL OR b.last_day <= CAST(:monthEnd AS date))
            UNION ALL
            SELECT 'invoice-line:' || l.invoice_item_number || ':earned', i.finance_profile_id::text, l.base_amount, b.total,
                   'The revenue for ' || l.first_day || ' to ' || l.last_day || ' is not the fee on the invoice'
            FROM invoice_items l
            JOIN invoice i ON i.invoice_id = l.invoice_id
            CROSS JOIN LATERAL (
                SELECT COALESCE(SUM(e.amount), 0) AS total FROM earned_fee e
                WHERE e.contract_id = l.contract_id AND e.fee_type = l.fee_type AND e.first_day BETWEEN l.first_day AND l.last_day
            ) b
            WHERE l.fee_type IS NOT NULL AND i.cycle_end <= :asOf AND b.total <> l.base_amount
            ORDER BY record_ref
            """.formatted(cycles("s.bill_day", "s.first_day", "s.last_day"));

    private static final String ACCOUNTS = """
            SELECT f.finance_profile_id, COALESCE(f.bill_cycle_day, 1) AS bill_cycle_day
            FROM finance_profile f
            WHERE EXISTS (SELECT 1 FROM contracts c WHERE c.finance_profile_id = f.finance_profile_id)
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public List<Finding> run(ReconciliationScope scope) {
        List<Long> accounts = new ArrayList<>();
        List<Date> lastBilledDays = new ArrayList<>();
        jdbc.query(ACCOUNTS, rs -> {
            accounts.add(rs.getLong("finance_profile_id"));
            lastBilledDays.add(Date.valueOf(RecordChecks.lastBilledDay(rs.getInt("bill_cycle_day"), scope.asOf())));
        });
        MapSqlParameterSource params = RecordChecks.parameters(scope)
                .addValue("accounts", RecordChecks.sqlArray("bigint", accounts))
                .addValue("lastBilledDays", RecordChecks.sqlArray("date", lastBilledDays));
        List<Finding> findings = new ArrayList<>(RecordChecks.query(jdbc, CheckCode.C10_FEES, C10, params));
        findings.addAll(RecordChecks.query(jdbc, CheckCode.C11_FEE_REVENUE, C11, params));
        // A calendar month is a bill cycle that starts on day 1, and gets the same days of grace.
        params.addValue("monthEnd", Date.valueOf(RecordChecks.lastBilledDay(1, scope.asOf())));
        findings.addAll(RecordChecks.query(jdbc, CheckCode.C16_EARNED_FEES, C16, params));
        return findings;
    }

    /**
     * SQL for the bill cycles around a period: first day, and first day of the next one. The same rule as
     * BillCycle: a bill day that a month does not have is the last day of that month.
     */
    private static String cycles(String billDay, String from, String to) {
        String start = "LEAST(%1$s + COALESCE(" + billDay + ", 1) - 1, CAST(%1$s + INTERVAL '1 month' AS date) - 1)";
        return "SELECT " + start.formatted("CAST(m AS date)") + " AS first_day, "
                + start.formatted("CAST(m + INTERVAL '1 month' AS date)") + " AS next_first "
                + "FROM generate_series(date_trunc('month', CAST(" + from + " AS timestamp)) - INTERVAL '1 month', "
                + "date_trunc('month', CAST(" + to + " AS timestamp)), INTERVAL '1 month') m";
    }
}
