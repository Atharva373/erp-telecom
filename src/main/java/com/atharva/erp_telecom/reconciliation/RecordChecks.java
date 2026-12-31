package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillCycle;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.support.AbstractSqlTypeValue;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.Date;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Checks C1 to C8: each compares one hop of the usage-to-cash chain with the hop before it and names
 * the records that do not match. One query per check, so the comparing happens in Postgres and only
 * the differences leave it (KDD-39). Read-only.
 *
 * Every query returns record_ref, billing_account, expected, actual and message, and at most one row
 * per record.
 */
@Component
@RequiredArgsConstructor
public class RecordChecks {

    /** The ledger keys AccountingService derives; joining on them finds a journal whatever the row's own pointer says. */
    static final String USAGE_JOURNAL_KEY =
            "CASE WHEN m.version = 1 THEN m.company_code || ':UNBILLED_REVENUE_ACCRUED:' || m.source_system || ':' "
                    + "|| m.source_event_id ELSE 'REVISION:' || m.id END";
    static final String INVOICE_JOURNAL_KEY =
            "i.company_code || ':INVOICE_GENERATED:BILLRUN:' || i.invoice_number";
    static final String CREDIT_NOTE_JOURNAL_KEY =
            "c.company_code || ':CREDIT_NOTE_ISSUED:CORRECTION:' || c.credit_note_number";

    private static final String USAGE_REF = "'usage:' || m.source_system || ':' || m.source_event_id "
            + "|| CASE WHEN m.version = 1 THEN '' ELSE ':v' || m.version END";

    /** Days after a cycle ends before its unbilled usage counts as missed by the bill run. */
    private static final int BILLING_GRACE_DAYS = 2;

    // A rejection is settled once the same event has become usage, by a replay or a corrected resend, or once
    // someone has discarded it.
    // An event sent several times is one problem, so its messages share one finding with the newest reason.
    // Unreadable messages carry no event id to share, so each keeps its own.
    private static final String C1 = """
            WITH open_rejection AS (
                SELECT r.*, CASE WHEN r.source_system IS NULL OR r.source_event_id IS NULL THEN r.id END AS unreadable_id
                FROM rejected_usage r
                WHERE r.original_timestamp < :usedBefore AND r.discarded_on IS NULL
                  AND NOT EXISTS (SELECT 1 FROM mediated_usage m
                                  WHERE m.source_system = r.source_system AND m.source_event_id = r.source_event_id)
            ), event AS (
                SELECT DISTINCT ON (source_system, source_event_id, unreadable_id) *,
                       COUNT(*) OVER (PARTITION BY source_system, source_event_id, unreadable_id) AS messages
                FROM open_rejection
                ORDER BY source_system, source_event_id, unreadable_id, original_timestamp DESC, id DESC
            )
            SELECT COALESCE('rejected:message:' || unreadable_id,
                            'rejected:event:' || source_system || ':' || source_event_id) AS record_ref,
                   NULL AS billing_account, NULL::numeric AS expected, NULL::numeric AS actual,
                   CASE WHEN unreadable_id IS NOT NULL THEN 'Unreadable message rejected'
                        ELSE 'Rejected ' || messages || ' time(s)' END
                       || ': ' || COALESCE(last_replay_result, reason, 'no reason recorded') AS message
            FROM event
            ORDER BY id
            """;

    // rated_quantity is stored with 6 decimals but was rated with all of them (1 KB = 0.0009765625 MB), so
    // the amount is right when it lies between the results for the smallest and largest quantity that
    // would be stored as this one.
    //
    // The price itself must be the one the price table has for the usage date. The table can gain an earlier
    // start date after the charge was made, so this finds charges made before a late price entry. A reversed
    // version charges nothing any more, so its price no longer matters.
    private static final String C2 = """
            SELECT record_ref, billing_account, ROUND(rated_quantity * expected_rate, 2) AS expected, amount AS actual, message
            FROM (
                SELECT m.id, %s AS record_ref, m.finance_profile_id::text AS billing_account, m.rated_quantity, m.amount,
                       CASE WHEN calc.wrong THEN m.rate_per_unit ELSE price.rate_per_unit END AS expected_rate,
                       CASE WHEN calc.wrong
                                THEN 'Amount does not follow from quantity ' || m.rated_quantity || ' and rate ' || m.rate_per_unit
                            WHEN m.status = 'REVERSED' THEN NULL
                            WHEN price.rate_per_unit IS NULL
                                THEN 'Charged at ' || m.rate_per_unit || ' but there is no ' || m.usage_type || ' price for ' || day.used_on
                            WHEN price.rate_per_unit <> m.rate_per_unit
                                THEN 'Charged at ' || m.rate_per_unit || ' but the ' || m.usage_type || ' price for ' || day.used_on
                                     || ' is ' || price.rate_per_unit
                       END AS message
                FROM mediated_usage m
                CROSS JOIN LATERAL (SELECT CAST(m.occurred_at AT TIME ZONE :zone AS date) AS used_on) day
                CROSS JOIN LATERAL (SELECT m.amount NOT BETWEEN ROUND((m.rated_quantity - 0.0000005) * m.rate_per_unit, 2)
                                                            AND ROUND((m.rated_quantity + 0.0000005) * m.rate_per_unit, 2) AS wrong) calc
                LEFT JOIN usage_rate used ON used.id = m.usage_rate_id
                LEFT JOIN contracts c ON c.contract_id = m.contract_id
                LEFT JOIN LATERAL (SELECT r.rate_per_unit FROM usage_rate r
                                   WHERE r.charge_plan_id = COALESCE(used.charge_plan_id, c.charge_plan_id)
                                     AND r.usage_type = m.usage_type AND r.effective_from <= day.used_on
                                   ORDER BY r.effective_from DESC, r.id DESC LIMIT 1) price ON true
                WHERE m.occurred_at < :usedBefore
            ) found
            WHERE message IS NOT NULL
            ORDER BY id
            """.formatted(USAGE_REF);

    private static final String C3 = """
            SELECT %s AS record_ref, m.finance_profile_id::text AS billing_account,
                   NULL::numeric AS expected, NULL::numeric AS actual,
                   COUNT(*) || ' different version(s) wait for a decision; charged version kept. Conflict id(s): '
                       || STRING_AGG(c.id::text, ', ' ORDER BY c.id) AS message
            FROM mediated_usage m
            JOIN usage_conflict c ON c.source_system = m.source_system AND c.source_event_id = m.source_event_id
            WHERE m.occurred_at < :usedBefore AND c.status = 'OPEN'
              AND NOT EXISTS (SELECT 1 FROM mediated_usage newer
                              WHERE newer.source_system = m.source_system AND newer.source_event_id = m.source_event_id
                                AND newer.version > m.version)
            GROUP BY m.id
            ORDER BY m.id
            """.formatted(USAGE_REF);

    private static final String C4 = """
            SELECT %s AS record_ref, m.finance_profile_id::text AS billing_account,
                   m.amount AS expected, COALESCE(j.total_debit, 0) AS actual,
                   CASE WHEN j.id IS NULL THEN 'Rated but never posted to the ledger'
                        ELSE 'Journal ' || j.id || ' exists but the usage is still RATED' END AS message
            FROM mediated_usage m
            LEFT JOIN journal_entries j ON j.idempotency_key = %s
            WHERE m.occurred_at < :usedBefore AND m.status = 'RATED' AND m.created_on < :stuckBefore
            ORDER BY m.id
            """.formatted(USAGE_REF, USAGE_JOURNAL_KEY);

    // Both directions: usage whose journal is missing or wrong, then journals without usage. A reversed version
    // needs its journal and the reversal; it never had one when it cost nothing.
    private static final String C5 = """
            SELECT * FROM (
                SELECT %s AS record_ref, m.finance_profile_id::text AS billing_account,
                       m.amount AS expected, COALESCE(j.total_debit, 0) AS actual,
                       CASE WHEN j.id IS NULL THEN 'Marked posted but has no journal'
                            WHEN m.status = 'REVERSED' AND r.id IS NULL
                                THEN 'Usage was reversed but journal ' || j.id || ' was not'
                            WHEN m.status <> 'REVERSED' AND j.reversed THEN 'Journal ' || j.id || ' was reversed'
                            WHEN j.total_debit <> m.amount THEN 'Journal ' || j.id || ' has another amount'
                            WHEN j.finance_profile_id IS DISTINCT FROM m.finance_profile_id::text
                                THEN 'Journal ' || j.id || ' is on billing account ' || COALESCE(j.finance_profile_id, 'none')
                            WHEN m.journal_entry_id IS DISTINCT FROM j.id
                                THEN 'Points to journal ' || COALESCE(m.journal_entry_id::text, 'none') || ' instead of ' || j.id
                       END AS message
                FROM mediated_usage m
                LEFT JOIN journal_entries j ON j.idempotency_key = %s
                LEFT JOIN journal_entries r ON r.idempotency_key = 'REVERSAL:' || j.id
                WHERE m.occurred_at < :usedBefore
                  AND (m.status IN ('POSTED', 'BILLED') OR (m.status = 'REVERSED' AND m.amount <> 0))
                UNION ALL
                SELECT 'journal:' || j.id, j.finance_profile_id, 0, j.total_debit,
                       'Usage journal without usage: ' || COALESCE(j.source_transaction_id, 'no source')
                FROM journal_entries j
                WHERE j.event_type = 'UNBILLED_REVENUE_ACCRUED' AND j.posting_date < :postedBefore
                  AND j.reversal_of IS NULL AND NOT j.reversed
                  AND NOT EXISTS (SELECT 1 FROM mediated_usage m WHERE %s = j.idempotency_key)
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """.formatted(USAGE_REF, USAGE_JOURNAL_KEY, USAGE_JOURNAL_KEY);

    // Usage that arrives or is posted after its own cycle was billed belongs to the next one (KDD-24), so the
    // latest of the usage, arrival and posting dates decides which bill run should have taken it.
    private static final String C6 = """
            SELECT %s AS record_ref, m.finance_profile_id::text AS billing_account,
                   m.amount AS expected, 0::numeric AS actual,
                   'Posted but not on any invoice; its cycle ended by ' || due.last_billed_day AS message
            FROM mediated_usage m
            JOIN unnest(CAST(:accounts AS bigint[]), CAST(:lastBilledDays AS date[])) AS due(account_id, last_billed_day)
              ON due.account_id = m.finance_profile_id
            WHERE m.status = 'POSTED' AND m.billed_invoice_id IS NULL
              AND GREATEST(CAST(m.occurred_at AT TIME ZONE :zone AS date), CAST(m.created_on AS date),
                           CAST(m.posting_date AS date)) <= due.last_billed_day
            ORDER BY m.id
            """.formatted(USAGE_REF);

    private static final String C6_ACCOUNTS = """
            SELECT f.finance_profile_id, COALESCE(f.bill_cycle_day, 1) AS bill_cycle_day
            FROM finance_profile f
            WHERE EXISTS (SELECT 1 FROM mediated_usage m
                          WHERE m.finance_profile_id = f.finance_profile_id
                            AND m.status = 'POSTED' AND m.billed_invoice_id IS NULL)
            """;

    // Invoices whose usage and fees do not add up, then billed usage whose invoice does not fit. A version that was
    // credited later still counts for its invoice, because the invoice never changes; it needs its credit note.
    private static final String C7 = """
            SELECT * FROM (
                SELECT 'invoice:' || i.invoice_number AS record_ref, i.finance_profile_id::text AS billing_account,
                       COALESCE(u.total, 0) + COALESCE(f.total, 0) AS expected, i.sub_total AS actual,
                       'Subtotal is not the sum of its ' || COALESCE(u.records, 0) || ' usage record(s) and '
                           || COALESCE(f.lines, 0) || ' fee line(s)' AS message
                FROM invoice i
                LEFT JOIN (SELECT billed_invoice_id, SUM(amount) AS total, COUNT(*) AS records
                           FROM mediated_usage WHERE billed_invoice_id IS NOT NULL
                           GROUP BY billed_invoice_id) u ON u.billed_invoice_id = i.invoice_id
                LEFT JOIN (SELECT invoice_id, SUM(base_amount) AS total, COUNT(*) AS lines
                           FROM invoice_items WHERE fee_type IS NOT NULL
                           GROUP BY invoice_id) f ON f.invoice_id = i.invoice_id
                WHERE i.finance_profile_id IS NOT NULL AND i.cycle_end <= :asOf
                  AND i.sub_total <> COALESCE(u.total, 0) + COALESCE(f.total, 0)
                UNION ALL
                SELECT %s, m.finance_profile_id::text, m.amount,
                       CASE WHEN i.invoice_id IS NULL THEN 0 ELSE m.amount END,
                       CASE WHEN m.status = 'BILLED' AND m.billed_invoice_id IS NULL THEN 'Marked billed without an invoice'
                            WHEN i.invoice_id IS NULL AND m.billed_invoice_id IS NOT NULL
                                THEN 'Invoice id ' || m.billed_invoice_id || ' does not exist'
                            WHEN i.finance_profile_id IS DISTINCT FROM m.finance_profile_id
                                THEN 'On invoice ' || i.invoice_number || ' of another billing account'
                            WHEN m.status NOT IN ('BILLED', 'REVERSED')
                                THEN 'On invoice ' || i.invoice_number || ' but still ' || m.status
                            WHEN m.status = 'REVERSED' AND c.id IS NULL
                                THEN 'On invoice ' || i.invoice_number || ' and reversed without a credit note'
                            WHEN m.status = 'BILLED' AND c.id IS NOT NULL
                                THEN 'Credited by ' || c.credit_note_number || ' but still BILLED'
                            WHEN c.invoice_id <> m.billed_invoice_id OR c.amount <> m.amount
                                THEN 'Credit note ' || c.credit_note_number || ' has another invoice or amount'
                       END
                FROM mediated_usage m
                LEFT JOIN invoice i ON i.invoice_id = m.billed_invoice_id
                LEFT JOIN credit_note c ON c.usage_id = m.id
                WHERE m.occurred_at < :usedBefore AND (m.status = 'BILLED' OR m.billed_invoice_id IS NOT NULL)
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """.formatted(USAGE_REF);

    // Both directions again: invoices whose journal is missing or wrong, then journals without an invoice, and
    // the same two for credit notes.
    private static final String C8 = """
            SELECT * FROM (
                SELECT 'invoice:' || i.invoice_number AS record_ref, i.finance_profile_id::text AS billing_account,
                       i.total_amount AS expected, COALESCE(j.total_debit, 0) AS actual,
                       CASE WHEN i.status = 'ISSUED' AND i.created_on >= :stuckBefore THEN NULL
                            WHEN i.status = 'ISSUED' THEN 'Issued but not marked posted'
                            WHEN j.id IS NULL THEN 'Marked posted but has no journal'
                            WHEN j.reversed THEN 'Journal ' || j.id || ' was reversed'
                            WHEN j.total_debit <> i.total_amount THEN 'Journal ' || j.id || ' has another amount'
                            WHEN j.finance_profile_id IS DISTINCT FROM i.finance_profile_id::text
                                THEN 'Journal ' || j.id || ' is on billing account ' || COALESCE(j.finance_profile_id, 'none')
                            WHEN i.journal_entry_id IS DISTINCT FROM j.id
                                THEN 'Points to journal ' || COALESCE(i.journal_entry_id::text, 'none') || ' instead of ' || j.id
                       END AS message
                FROM invoice i
                LEFT JOIN journal_entries j ON j.idempotency_key = %s
                WHERE i.finance_profile_id IS NOT NULL AND i.cycle_end <= :asOf
                UNION ALL
                SELECT 'journal:' || j.id, j.finance_profile_id, 0, j.total_debit,
                       'Invoice journal without an invoice: ' || COALESCE(j.source_transaction_id, 'no source')
                FROM journal_entries j
                WHERE j.event_type = 'INVOICE_GENERATED' AND j.posting_date < :postedBefore
                  AND j.reversal_of IS NULL AND NOT j.reversed
                  AND NOT EXISTS (SELECT 1 FROM invoice i WHERE %s = j.idempotency_key)
                UNION ALL
                SELECT 'credit-note:' || c.credit_note_number, c.finance_profile_id::text,
                       c.total_amount, COALESCE(j.total_debit, 0),
                       CASE WHEN j.id IS NULL THEN 'Has no journal'
                            WHEN j.reversed THEN 'Journal ' || j.id || ' was reversed'
                            WHEN j.total_debit <> c.total_amount THEN 'Journal ' || j.id || ' has another amount'
                            WHEN j.finance_profile_id IS DISTINCT FROM c.finance_profile_id::text
                                THEN 'Journal ' || j.id || ' is on billing account ' || COALESCE(j.finance_profile_id, 'none')
                            WHEN c.journal_entry_id <> j.id
                                THEN 'Points to journal ' || c.journal_entry_id || ' instead of ' || j.id
                       END
                FROM credit_note c
                LEFT JOIN journal_entries j ON j.idempotency_key = %s
                WHERE c.posting_date < :postedBefore
                UNION ALL
                SELECT 'journal:' || j.id, j.finance_profile_id, 0, j.total_debit,
                       'Credit note journal without a credit note: ' || COALESCE(j.source_transaction_id, 'no source')
                FROM journal_entries j
                WHERE j.event_type = 'CREDIT_NOTE_ISSUED' AND j.posting_date < :postedBefore
                  AND j.reversal_of IS NULL AND NOT j.reversed
                  AND NOT EXISTS (SELECT 1 FROM credit_note c WHERE %s = j.idempotency_key)
            ) found
            WHERE message IS NOT NULL
            ORDER BY record_ref
            """.formatted(INVOICE_JOURNAL_KEY, INVOICE_JOURNAL_KEY, CREDIT_NOTE_JOURNAL_KEY, CREDIT_NOTE_JOURNAL_KEY);

    private static final Map<CheckCode, String> SAME_PARAMETERS = Map.of(
            CheckCode.C1_REJECTED_USAGE, C1,
            CheckCode.C2_RATING, C2,
            CheckCode.C3_CONFLICTING_PAYLOAD, C3,
            CheckCode.C4_RATED_NOT_POSTED, C4,
            CheckCode.C5_USAGE_JOURNAL, C5,
            CheckCode.C7_INVOICE_USAGE, C7,
            CheckCode.C8_INVOICE_JOURNAL, C8);

    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId ledgerZone;

    public List<Finding> run(ReconciliationScope scope) {
        MapSqlParameterSource params = parameters(scope).addValue("zone", ledgerZone.getId());
        List<Finding> findings = new ArrayList<>();
        for (CheckCode check : CheckCode.values()) {
            if (SAME_PARAMETERS.containsKey(check)) {
                findings.addAll(query(jdbc, check, SAME_PARAMETERS.get(check), params));
            } else if (check == CheckCode.C6_POSTED_NOT_BILLED) {
                findings.addAll(postedNotBilled(scope.asOf()));
            }
        }
        return findings;
    }

    /** The cycle rule stays in BillCycle: it gives each account its last day that should be billed by now. */
    private List<Finding> postedNotBilled(LocalDate asOf) {
        List<Long> accounts = new ArrayList<>();
        List<Date> lastBilledDays = new ArrayList<>();
        jdbc.query(C6_ACCOUNTS, rs -> {
            accounts.add(rs.getLong("finance_profile_id"));
            lastBilledDays.add(Date.valueOf(lastBilledDay(rs.getInt("bill_cycle_day"), asOf)));
        });
        return query(jdbc, CheckCode.C6_POSTED_NOT_BILLED, C6, new MapSqlParameterSource()
                .addValue("accounts", sqlArray("bigint", accounts))
                .addValue("lastBilledDays", sqlArray("date", lastBilledDays))
                .addValue("zone", ledgerZone.getId()));
    }

    /** The end of the newest cycle that ended at least BILLING_GRACE_DAYS before asOf. */
    static LocalDate lastBilledDay(int billCycleDay, LocalDate asOf) {
        return BillCycle.containing(billCycleDay, asOf.minusDays(BILLING_GRACE_DAYS - 1)).start().minusDays(1);
    }

    static AbstractSqlTypeValue sqlArray(String elementType, List<?> values) {
        return new AbstractSqlTypeValue() {
            @Override
            protected Object createTypeValue(Connection con, int sqlType, String typeName) throws SQLException {
                return con.createArrayOf(elementType, values.toArray());
            }
        };
    }

    static MapSqlParameterSource parameters(ReconciliationScope scope) {
        return new MapSqlParameterSource()
                .addValue("asOf", scope.asOf())
                .addValue("usedBefore", scope.usedBefore().atOffset(ZoneOffset.UTC))
                .addValue("postedBefore", scope.postedBefore())
                .addValue("stuckBefore", scope.stuckBefore());
    }

    static List<Finding> query(NamedParameterJdbcTemplate jdbc, CheckCode check, String sql,
                               MapSqlParameterSource params) {
        return jdbc.query(sql, params, (rs, n) -> new Finding(check, rs.getString("record_ref"),
                rs.getString("billing_account"), rs.getBigDecimal("expected"), rs.getBigDecimal("actual"),
                rs.getString("message")));
    }
}
