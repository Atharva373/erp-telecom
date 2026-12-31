-- One-off upgrade of an EXISTING dev database for slice 10. Safe to run more than once. Start the new app once before,
-- so that its table exists, and run slice9-upgrade.sql first.
--   docker exec -i photon-postgres psql -v ON_ERROR_STOP=1 -U photon -d photon_erp < docs/demo/slice10-upgrade.sql

-- Step 2: fees become revenue by the days of service. Until this has run, the bill run refuses invoices with fees.
BEGIN;
-- An invoice that the old version saved but did not post would be posted with the new rule, without its fees in 1150.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM invoice i JOIN invoice_items l ON l.invoice_id = i.invoice_id
               WHERE l.fee_type IS NOT NULL AND i.journal_entry_id IS NULL
                 AND NOT EXISTS (SELECT 1 FROM earned_fee e WHERE e.contract_id = l.contract_id AND e.fee_type = l.fee_type
                                   AND e.first_day BETWEEN l.first_day AND l.last_day)) THEN
        RAISE EXCEPTION 'There are invoices with fees that are not posted. Run the bill run with the old version first';
    END IF;
END $$;

-- The invoice takes usage and fees out of 1150 and books no revenue.
DELETE FROM posting_rule_lines l USING posting_rules r
WHERE r.id = l.posting_rule_id AND r.event_type = 'INVOICE_GENERATED' AND l.amount_expression LIKE '%\_FEE\_AMOUNT';
UPDATE posting_rule_lines l SET amount_expression = '#AMOUNT'
FROM posting_rules r
WHERE r.id = l.posting_rule_id AND r.event_type = 'INVOICE_GENERATED' AND l.amount_expression = '#USAGE_AMOUNT';
UPDATE posting_rules SET description = 'Invoice: unbilled to billed, plus GST output' WHERE event_type = 'INVOICE_GENERATED';

INSERT INTO posting_rules (posting_rule_code, event_type, description, active, effective_from, created_on)
SELECT n.code, n.event, n.description, true, DATE '2026-01-01', NOW()
FROM (VALUES ('FEES_EARNED', 'REVENUE_RECOGNIZED_SUBSCRIPTION', 'Earned fees: unbilled to revenue'),
             ('FEES_TAKEN_BACK', 'REVENUE_REVERSAL', 'Fees that were not earned: revenue to unbilled')) AS n(code, event, description)
WHERE NOT EXISTS (SELECT 1 FROM posting_rules r WHERE r.event_type = n.event);
INSERT INTO posting_rule_lines (posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
SELECT r.id, c.id, n.side, n.sort_order, n.expression, NOW()
FROM (VALUES ('FEES_EARNED', '1150', 'DEBIT', 10, '#AMOUNT'),
             ('FEES_EARNED', '4200', 'CREDIT', 20, '#MONTHLY_FEE_AMOUNT'),
             ('FEES_EARNED', '4300', 'CREDIT', 21, '#ONE_OFF_FEE_AMOUNT'),
             ('FEES_TAKEN_BACK', '4200', 'DEBIT', 10, '#MONTHLY_FEE_AMOUNT'),
             ('FEES_TAKEN_BACK', '4300', 'DEBIT', 11, '#ONE_OFF_FEE_AMOUNT'),
             ('FEES_TAKEN_BACK', '1150', 'CREDIT', 20, '#AMOUNT')) AS n(rule, code, side, sort_order, expression)
JOIN posting_rules r ON r.posting_rule_code = n.rule
JOIN chart_of_accounts c ON c.account_code = n.code
WHERE NOT EXISTS (SELECT 1 FROM posting_rule_lines l WHERE l.posting_rule_id = r.id AND l.sort_order = n.sort_order);

-- Fees of earlier invoices were revenue on the day of the invoice, and stay there (D8 of the design).
INSERT INTO earned_fee (contract_id, finance_profile_id, fee_type, first_day, last_day, amount, posting_date, journal_entry_id, created_on)
SELECT l.contract_id, i.finance_profile_id, l.fee_type, l.first_day, l.last_day, l.base_amount, j.posting_date, j.id, NOW()
FROM invoice_items l
JOIN invoice i ON i.invoice_id = l.invoice_id
JOIN journal_entries j ON j.id = i.journal_entry_id
WHERE l.fee_type IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM earned_fee e WHERE e.contract_id = l.contract_id AND e.fee_type = l.fee_type
                    AND e.first_day BETWEEN l.first_day AND l.last_day);
COMMIT;

-- Step 5: the table of the old revenue recognition, which nothing ever wrote to. It stays when it is not empty.
DO $$
DECLARE
    used boolean;
BEGIN
    IF to_regclass('revenue_schedules') IS NOT NULL THEN
        EXECUTE 'SELECT EXISTS (SELECT 1 FROM revenue_schedules)' INTO used;
        IF used THEN
            RAISE NOTICE 'revenue_schedules has rows and is kept';
        ELSE
            DROP TABLE revenue_schedules;
        END IF;
    END IF;
END $$;

-- Step 6: check C16 is a new value.
ALTER TABLE reconciliation_finding DROP CONSTRAINT IF EXISTS reconciliation_finding_check_code_check;
