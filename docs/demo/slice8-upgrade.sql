-- One-off upgrade of an EXISTING dev database for slice 8. Safe to run more than once. Start the new app once before,
-- so that its tables exist, and run slice7-upgrade.sql first.
--   docker exec -i photon-postgres psql -v ON_ERROR_STOP=1 -U photon -d photon_erp < docs/demo/slice8-upgrade.sql

-- Step 1: payments now belong to a billing account and are in the table payment. The old table was never used; it
-- stays if there is anything in it after all.
DO $$
DECLARE
    used BOOLEAN;
BEGIN
    IF to_regclass('payments') IS NOT NULL THEN
        EXECUTE 'SELECT EXISTS (SELECT 1 FROM payments)' INTO used;
        IF used THEN
            RAISE NOTICE 'The old table payments has rows and stays. Nothing reads it any more.';
        ELSE
            DROP TABLE payments;
        END IF;
    END IF;
END $$;
-- Whether an invoice is paid follows from its payments. This column was never filled.
ALTER TABLE invoice DROP COLUMN IF EXISTS payment_status;

-- Step 2: the bank account and the rule for payments. Without them a payment is refused.
BEGIN;
INSERT INTO chart_of_accounts (account_code, account_name, category, subtype, normal_balance, active, effective_from, created_on)
SELECT '1010', 'Bank', 'ASSET', 'BANK', 'DEBIT', true, DATE '2026-01-01', NOW()
WHERE NOT EXISTS (SELECT 1 FROM chart_of_accounts WHERE account_code = '1010');
INSERT INTO posting_rules (posting_rule_code, event_type, description, active, effective_from, created_on)
SELECT 'CUSTOMER_PAYMENT', 'PAYMENT_RECEIVED_POSTPAID', 'Payment: bank to receivables', true, DATE '2026-01-01', NOW()
WHERE NOT EXISTS (SELECT 1 FROM posting_rules WHERE event_type = 'PAYMENT_RECEIVED_POSTPAID');
INSERT INTO posting_rule_lines (posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
SELECT r.id, c.id, n.side, n.sort_order, '#AMOUNT', NOW()
FROM posting_rules r
CROSS JOIN (VALUES ('1010', 'DEBIT', 10), ('1100', 'CREDIT', 20)) AS n(code, side, sort_order)
JOIN chart_of_accounts c ON c.account_code = n.code
WHERE r.posting_rule_code = 'CUSTOMER_PAYMENT'
  AND NOT EXISTS (SELECT 1 FROM posting_rule_lines l WHERE l.posting_rule_id = r.id);
COMMIT;

-- Step 6: the checks C12 to C14 are new values. Hibernate made this check with the old list and never changes it.
ALTER TABLE reconciliation_finding DROP CONSTRAINT IF EXISTS reconciliation_finding_check_code_check;
