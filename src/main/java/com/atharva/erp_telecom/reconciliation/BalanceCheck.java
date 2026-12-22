package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Check C9: per billing account, the balance of 1150 Unbilled Receivables must equal the usage that is
 * not invoiced yet. It adds up journal lines, which no record check reads, so it also catches journals
 * those checks never look at, such as a manual entry (KDD-40).
 */
@Component
@RequiredArgsConstructor
public class BalanceCheck {

    // "Not invoiced as of D" goes by dates, not by today's status: usage on an invoice whose cycle ends
    // after D was still unbilled on D. A row whose journal exists but whose status update has not
    // happened yet counts as posted, so work in progress does not look like a difference.
    private static final String C9 = """
            WITH ledger AS (
                SELECT COALESCE(j.finance_profile_id, 'none') AS account,
                       SUM(CASE WHEN l.entry_type = 'DEBIT' THEN l.amount ELSE -l.amount END) AS balance
                FROM journal_entry_lines l
                JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code = '1150' AND j.posting_date < :postedBefore
                GROUP BY 1
            ), unbilled AS (
                SELECT m.finance_profile_id::text AS account, SUM(m.amount) AS total
                FROM mediated_usage m
                LEFT JOIN invoice i ON i.invoice_id = m.billed_invoice_id
                WHERE m.occurred_at < :usedBefore
                  AND (m.status IN ('POSTED', 'BILLED')
                       OR m.status = 'RATED' AND EXISTS (SELECT 1 FROM journal_entries uj WHERE uj.idempotency_key = %s))
                  AND (i.invoice_id IS NULL OR i.cycle_end > :asOf
                       OR i.status = 'ISSUED' AND NOT EXISTS (SELECT 1 FROM journal_entries ij WHERE ij.idempotency_key = %s))
                GROUP BY 1
            )
            SELECT 'account:' || account AS record_ref, NULLIF(account, 'none') AS billing_account,
                   COALESCE(u.total, 0) AS expected, COALESCE(l.balance, 0) AS actual,
                   'Balance of 1150 Unbilled Receivables is not the unbilled usage' AS message
            FROM ledger l FULL JOIN unbilled u USING (account)
            WHERE COALESCE(u.total, 0) <> COALESCE(l.balance, 0)
            ORDER BY account
            """.formatted(RecordChecks.USAGE_JOURNAL_KEY, RecordChecks.INVOICE_JOURNAL_KEY);

    private final NamedParameterJdbcTemplate jdbc;

    public List<Finding> run(ReconciliationScope scope) {
        return RecordChecks.query(jdbc, CheckCode.C9_UNBILLED_BALANCE, C9, RecordChecks.parameters(scope));
    }
}
