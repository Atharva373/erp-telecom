-- One-off upgrade of an EXISTING dev database for slice 9. Safe to run more than once. Start the new app once before,
-- so that its columns exist, and run slice8-upgrade.sql first.
--   docker exec -i photon-postgres psql -v ON_ERROR_STOP=1 -U photon -d photon_erp < docs/demo/slice9-upgrade.sql

-- Step 1: equity and expenses, which only journals by hand use, and the accounts that such a journal may use.
BEGIN;
INSERT INTO chart_of_accounts (account_code, account_name, category, normal_balance, active, effective_from, created_on)
SELECT n.code, n.name, n.category, n.side, true, DATE '2026-01-01', NOW()
FROM (VALUES ('3000', 'Owner''s Capital', 'EQUITY', 'CREDIT'), ('5100', 'Office Rent', 'EXPENSE', 'DEBIT')) AS n(code, name, category, side)
WHERE NOT EXISTS (SELECT 1 FROM chart_of_accounts c WHERE c.account_code = n.code);
UPDATE chart_of_accounts SET manual_posting = true WHERE account_code IN ('1010', '2210', '2220', '2230', '3000', '5100');
COMMIT;

-- Step 6: a journal by hand has no posting rule and is a new kind of event. Hibernate never loosens an old column.
ALTER TABLE journal_entries ALTER COLUMN posting_rule_id DROP NOT NULL;
ALTER TABLE journal_entries DROP CONSTRAINT IF EXISTS journal_entries_event_type_check;

-- Step 7: check C15 is a new value.
ALTER TABLE reconciliation_finding DROP CONSTRAINT IF EXISTS reconciliation_finding_check_code_check;
