package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Check C15, for the reports of slice 9: every journal is complete and in balance, and its accounts are in the chart.
 * The reports only add up lines, so one bad journal would make every report after it wrong.
 */
@Component
@RequiredArgsConstructor
public class LedgerChecks {

    private static final String C15 = """
            SELECT * FROM (
                SELECT 'journal:' || j.id AS record_ref, j.finance_profile_id AS billing_account,
                       CASE WHEN t.debit <> t.credit THEN t.debit ELSE j.total_debit END AS expected,
                       CASE WHEN t.debit = t.credit AND t.debit = j.total_debit THEN j.total_credit
                            ELSE COALESCE(t.credit, 0) END AS actual,
                       CASE WHEN t.journal_entry_id IS NULL THEN 'Has no lines'
                            WHEN t.debit <> t.credit THEN 'Debit and credit lines are not equal'
                            WHEN t.debit <> j.total_debit OR t.credit <> j.total_credit
                                THEN 'Lines do not add up to the totals of the journal'
                            WHEN t.unknown IS NOT NULL THEN 'Uses account ' || t.unknown || ', which is not in the chart'
                            WHEN t.moved IS NOT NULL THEN 'Account ' || t.moved || ' has another category in the chart'
                       END AS message
                FROM journal_entries j
                LEFT JOIN (
                    SELECT l.journal_entry_id,
                           COALESCE(SUM(l.amount) FILTER (WHERE l.entry_type = 'DEBIT'), 0) AS debit,
                           COALESCE(SUM(l.amount) FILTER (WHERE l.entry_type = 'CREDIT'), 0) AS credit,
                           MIN(l.account_code) FILTER (WHERE c.id IS NULL) AS unknown,
                           MIN(l.account_code) FILTER (WHERE c.category <> l.account_category) AS moved
                    FROM journal_entry_lines l
                    LEFT JOIN chart_of_accounts c ON c.account_code = l.account_code
                    GROUP BY l.journal_entry_id
                ) t ON t.journal_entry_id = j.id
                WHERE j.posting_date < :postedBefore
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public List<Finding> run(ReconciliationScope scope) {
        return RecordChecks.query(jdbc, CheckCode.C15_LEDGER, C15, RecordChecks.parameters(scope));
    }
}
