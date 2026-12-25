package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Checks C12 to C14, for the payments of slice 8: every payment has its journal, the receivables account has the
 * balance that follows from invoices, credit notes and payments, and the money is used for the right invoices.
 */
@Component
@RequiredArgsConstructor
public class PaymentChecks {

    private static final String PAYMENT_JOURNAL_KEY =
            "p.company_code || ':PAYMENT_RECEIVED_POSTPAID:PAYMENT:' || p.payment_number";

    private static final String C12 = """
            SELECT * FROM (
                SELECT 'payment:' || p.payment_number AS record_ref, p.finance_profile_id::text AS billing_account,
                       p.amount AS expected,
                       CASE WHEN p.reversed_on < :postedBefore AND j.total_debit = p.amount
                                THEN COALESCE(r.total_debit, 0) ELSE COALESCE(j.total_debit, 0) END AS actual,
                       CASE WHEN j.id IS NULL THEN 'Has no journal'
                            WHEN j.total_debit <> p.amount THEN 'Journal ' || j.id || ' has another amount'
                            WHEN j.finance_profile_id IS DISTINCT FROM p.finance_profile_id::text
                                THEN 'Journal ' || j.id || ' is on billing account ' || COALESCE(j.finance_profile_id, 'none')
                            WHEN p.journal_entry_id <> j.id
                                THEN 'Points to journal ' || p.journal_entry_id || ' instead of ' || j.id
                            WHEN p.reversed_on IS NULL AND j.reversed
                                THEN 'Journal ' || j.id || ' was reversed but the payment was not'
                            WHEN p.reversed_on < :postedBefore AND r.id IS NULL THEN 'Reversed but has no reversal journal'
                            WHEN p.reversed_on < :postedBefore AND r.total_debit <> p.amount
                                THEN 'Reversal journal ' || r.id || ' has another amount'
                            WHEN p.reversed_on < :postedBefore AND p.reversal_journal_entry_id IS DISTINCT FROM r.id
                                THEN 'Points to reversal journal ' || COALESCE(p.reversal_journal_entry_id::text, 'none')
                                     || ' instead of ' || r.id
                       END AS message
                FROM payment p
                LEFT JOIN journal_entries j ON j.idempotency_key = %1$s
                LEFT JOIN journal_entries r ON r.reversal_of = j.id
                WHERE p.posting_date < :postedBefore
                UNION ALL
                SELECT 'journal:' || j.id, j.finance_profile_id, 0, j.total_debit,
                       'Payment journal without a payment: ' || COALESCE(j.source_transaction_id, 'no source')
                FROM journal_entries j
                WHERE j.event_type = 'PAYMENT_RECEIVED_POSTPAID' AND j.posting_date < :postedBefore
                  AND j.reversal_of IS NULL AND NOT j.reversed
                  AND NOT EXISTS (SELECT 1 FROM payment p WHERE %1$s = j.idempotency_key)
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """.formatted(PAYMENT_JOURNAL_KEY);

    // By posting dates, like C9, so that any past day can be checked again.
    private static final String C13 = """
            WITH ledger AS (
                SELECT COALESCE(j.finance_profile_id, 'none') AS account,
                       SUM(CASE WHEN l.entry_type = 'DEBIT' THEN l.amount ELSE -l.amount END) AS balance
                FROM journal_entry_lines l
                JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code = '1100' AND j.posting_date < :postedBefore
                GROUP BY 1
            ), movement AS (
                SELECT i.finance_profile_id::text AS account, i.total_amount AS amount,
                       COALESCE(i.posting_date, ij.posting_date) AS moved_on
                FROM invoice i
                LEFT JOIN journal_entries ij ON ij.idempotency_key = %s
                WHERE i.finance_profile_id IS NOT NULL
                UNION ALL
                SELECT c.finance_profile_id::text, -c.total_amount, c.posting_date FROM credit_note c
                UNION ALL
                SELECT p.finance_profile_id::text, -p.amount, p.posting_date FROM payment p
                UNION ALL
                SELECT p.finance_profile_id::text, p.amount, p.reversed_on FROM payment p
            ), owed AS (
                SELECT account, SUM(amount) AS total
                FROM movement
                WHERE moved_on < :postedBefore
                GROUP BY account
            )
            SELECT 'account:' || account AS record_ref, NULLIF(account, 'none') AS billing_account,
                   COALESCE(o.total, 0) AS expected, COALESCE(l.balance, 0) AS actual,
                   'Balance of 1100 Accounts Receivable is not invoices minus credit notes and payments' AS message
            FROM ledger l FULL JOIN owed o USING (account)
            WHERE COALESCE(o.total, 0) <> COALESCE(l.balance, 0)
            ORDER BY account
            """.formatted(RecordChecks.INVOICE_JOURNAL_KEY);

    // About the present and not about asOf: what a payment pays may change every day, only the result must be right.
    // A bill run matches after all its invoices are posted, so an invoice that was just made may still wait for money.
    private static final String C14 = """
            WITH invoice_state AS (
                SELECT i.invoice_id, i.invoice_number, i.finance_profile_id AS account, i.status, i.created_on,
                       i.total_amount - (SELECT COALESCE(SUM(c.total_amount), 0) FROM credit_note c
                                         WHERE c.invoice_id = i.invoice_id) AS to_pay,
                       (SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocation a WHERE a.invoice_id = i.invoice_id) AS paid
                FROM invoice i
                WHERE i.finance_profile_id IS NOT NULL
            ), payment_state AS (
                SELECT p.id, p.payment_number, p.finance_profile_id AS account,
                       CASE WHEN p.reversed_on IS NULL THEN p.amount ELSE 0 END AS usable,
                       (SELECT COALESCE(SUM(a.amount), 0) FROM payment_allocation a WHERE a.payment_id = p.id) AS used,
                       EXISTS (SELECT 1 FROM payment_allocation a LEFT JOIN invoice i ON i.invoice_id = a.invoice_id
                               WHERE a.payment_id = p.id AND i.finance_profile_id IS DISTINCT FROM p.finance_profile_id
                       ) AS other_account
                FROM payment p
            ), waiting AS (
                SELECT i.account, i.open, p.unused
                FROM (SELECT account, SUM(to_pay - paid) AS open FROM invoice_state
                      WHERE status = 'POSTED' AND to_pay > paid AND created_on < :stuckBefore GROUP BY account) i
                JOIN (SELECT account, SUM(usable - used) AS unused FROM payment_state
                      WHERE usable > used GROUP BY account) p ON p.account = i.account
            )
            SELECT * FROM (
                SELECT 'invoice:' || invoice_number AS record_ref, account::text AS billing_account,
                       to_pay AS expected, paid AS actual,
                       CASE WHEN paid < 0 THEN 'Less than nothing is paid'
                            WHEN paid > to_pay THEN 'Paid more than its total minus credit notes'
                            WHEN paid > 0 AND status <> 'POSTED' THEN 'Paid but not posted'
                       END AS message
                FROM invoice_state
                UNION ALL
                SELECT 'payment:' || payment_number, account::text, usable, used,
                       CASE WHEN other_account THEN 'Pays an invoice of another billing account'
                            WHEN used < 0 THEN 'Less than nothing is used'
                            WHEN used > usable THEN 'Used for more than its amount'
                       END
                FROM payment_state
                UNION ALL
                SELECT 'account:' || account, account::text, 0, LEAST(open, unused),
                       'Has unused money ' || unused || ' next to open invoices of ' || open
                FROM waiting
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public List<Finding> run(ReconciliationScope scope) {
        MapSqlParameterSource params = RecordChecks.parameters(scope);
        List<Finding> findings = new ArrayList<>(RecordChecks.query(jdbc, CheckCode.C12_PAYMENT_JOURNAL, C12, params));
        findings.addAll(RecordChecks.query(jdbc, CheckCode.C13_RECEIVABLES_BALANCE, C13, params));
        findings.addAll(RecordChecks.query(jdbc, CheckCode.C14_PAYMENT_USE, C14, params));
        return findings;
    }
}
