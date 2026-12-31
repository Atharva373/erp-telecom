-- One-off upgrade of an EXISTING dev database for slice 7. Safe to run more than once. New databases need nothing:
-- usage-demo-seed.sql has all of this. Run slice6-upgrade.sql first (it moves the id counters past the seeded rows).
--   docker exec -i photon-postgres psql -U photon -d photon_erp < docs/demo/slice7-upgrade.sql

-- Step 2: accounts for the fees, and the invoice rule that uses them. Until this has run, the rule would put fees on
-- 1150 Unbilled Receivables, so the bill run refuses invoices with fees.
BEGIN;
INSERT INTO chart_of_accounts (account_code, account_name, category, subtype, normal_balance, active, effective_from, created_on)
SELECT code, name, 'REVENUE', subtype, 'CREDIT', true, DATE '2026-01-01', NOW()
FROM (VALUES ('4200', 'Subscription Revenue', 'SUBSCRIPTION_REVENUE'),
             ('4300', 'One-off Fee Revenue', 'ONE_TIME_REVENUE')) AS a(code, name, subtype)
WHERE NOT EXISTS (SELECT 1 FROM chart_of_accounts c WHERE c.account_code = a.code);

UPDATE posting_rule_lines l SET amount_expression = '#USAGE_AMOUNT'
FROM posting_rules r, chart_of_accounts c
WHERE r.id = l.posting_rule_id AND c.id = l.account_id
  AND r.event_type = 'INVOICE_GENERATED' AND c.account_code = '1150' AND l.amount_expression = '#AMOUNT'
  AND NOT EXISTS (SELECT 1 FROM posting_rules WHERE event_type = 'REVENUE_RECOGNIZED_SUBSCRIPTION');   -- slice 10 is there

INSERT INTO posting_rule_lines (posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
SELECT r.id, c.id, 'CREDIT', n.sort_order, n.expression, NOW()
FROM posting_rules r
CROSS JOIN (VALUES ('4200', 21, '#MONTHLY_FEE_AMOUNT'), ('4300', 22, '#ONE_OFF_FEE_AMOUNT')) AS n(code, sort_order, expression)
JOIN chart_of_accounts c ON c.account_code = n.code
WHERE r.event_type = 'INVOICE_GENERATED'
  AND NOT EXISTS (SELECT 1 FROM posting_rule_lines l WHERE l.posting_rule_id = r.id AND l.amount_expression = n.expression)
  AND NOT EXISTS (SELECT 1 FROM posting_rules WHERE event_type = 'REVENUE_RECOGNIZED_SUBSCRIPTION');

UPDATE posting_rules SET description = 'Invoice: usage from unbilled to billed, fees to revenue, plus GST output'
WHERE event_type = 'INVOICE_GENERATED'
  AND NOT EXISTS (SELECT 1 FROM posting_rules WHERE event_type = 'REVENUE_RECOGNIZED_SUBSCRIPTION');
COMMIT;

-- Step 5: the reconciliation has two more checks. The CHECK that Hibernate wrote for the old codes would refuse their
-- findings.
ALTER TABLE reconciliation_finding DROP CONSTRAINT IF EXISTS reconciliation_finding_check_code_check;
