package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Check C9: per billing account, the balance of 1150 Unbilled Receivables must equal the usage and the
 * earned fees that are not invoiced yet. It adds up journal lines, which no record check reads, so it also catches journals
 * those checks never look at, such as a manual entry (KDD-40).
 */
@Component
@RequiredArgsConstructor
public class BalanceCheck {

    // Every version of a usage adds its amount on the day it was posted and takes it off on the day its invoice
    // was posted or the version was reversed. A credit note puts it back before the reversal takes it off. Going by posting dates, not by today's status or the usage date, keeps any past day right
    // when a late posting lands in a later period (KDD-48). The journal's date stands in while the status
    // update has not happened yet, so work in progress does not look like a difference; without a journal
    // there is no date and no movement.
    private static final String C9 = """
            WITH ledger AS (
                SELECT COALESCE(j.finance_profile_id, 'none') AS account,
                       SUM(CASE WHEN l.entry_type = 'DEBIT' THEN l.amount ELSE -l.amount END) AS balance
                FROM journal_entry_lines l
                JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code = '1150' AND j.posting_date < :postedBefore
                GROUP BY 1
            ), movement AS (
                SELECT m.finance_profile_id::text AS account, m.amount,
                       COALESCE(m.posting_date, uj.posting_date) AS moved_on
                FROM mediated_usage m
                LEFT JOIN journal_entries uj ON uj.idempotency_key = %s
                UNION ALL
                SELECT m.finance_profile_id::text, -m.amount, COALESCE(i.posting_date, ij.posting_date)
                FROM mediated_usage m
                JOIN invoice i ON i.invoice_id = m.billed_invoice_id
                LEFT JOIN journal_entries ij ON ij.idempotency_key = %s
                UNION ALL
                SELECT m.finance_profile_id::text, -m.amount, m.reversed_on
                FROM mediated_usage m
                WHERE m.status = 'REVERSED'
                UNION ALL
                SELECT c.finance_profile_id::text, c.amount, c.posting_date
                FROM credit_note c
                UNION ALL
                SELECT e.finance_profile_id::text, e.amount, e.posting_date
                FROM earned_fee e
                UNION ALL
                SELECT i.finance_profile_id::text, -l.base_amount, COALESCE(i.posting_date, ij.posting_date)
                FROM invoice_items l
                JOIN invoice i ON i.invoice_id = l.invoice_id
                LEFT JOIN journal_entries ij ON ij.idempotency_key = %s
                WHERE l.fee_type IS NOT NULL
            ), unbilled AS (
                SELECT account, SUM(amount) AS total
                FROM movement
                WHERE moved_on < :postedBefore
                GROUP BY account
            )
            SELECT 'account:' || account AS record_ref, NULLIF(account, 'none') AS billing_account,
                   COALESCE(u.total, 0) AS expected, COALESCE(l.balance, 0) AS actual,
                   'Balance of 1150 Unbilled Receivables is not the unbilled usage and fees' AS message
            FROM ledger l FULL JOIN unbilled u USING (account)
            WHERE COALESCE(u.total, 0) <> COALESCE(l.balance, 0)
            ORDER BY account
            """.formatted(RecordChecks.USAGE_JOURNAL_KEY, RecordChecks.INVOICE_JOURNAL_KEY,
                    RecordChecks.INVOICE_JOURNAL_KEY);

    private final NamedParameterJdbcTemplate jdbc;

    public List<Finding> run(ReconciliationScope scope) {
        return RecordChecks.query(jdbc, CheckCode.C9_UNBILLED_BALANCE, C9, RecordChecks.parameters(scope));
    }
}
