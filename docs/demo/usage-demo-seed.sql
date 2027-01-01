-- Demo master data for slices 1 and 2 (company, customer, billing account, plan, contract SUB-1001,
-- posting rules, GST rate, Dec 2026 and Jan 2027 periods).
-- Run once against the compose Postgres after the app has started once (it creates the tables):
--   docker exec -i photon-postgres psql -U photon -d photon_erp < docs/demo/usage-demo-seed.sql
-- Then run docs/demo/slice6-upgrade.sql the same way and restart the app: these rows have fixed ids, and the
-- id counters must move past them before the API can add customers, orders and so on.
-- Safe to re-run: existing rows with the same primary key are left alone.


INSERT INTO companies (company_id, company_code, company_name, document_prefix, address_line1, city, pin_code, gst_number,
                       state_code, currency_code, parent, created_on, updated_on)
VALUES (1, 'PHOTON_MH', 'Photon Networks LLP - Maharashtra', 'MH', '1 Example Road', 'Mumbai', '400001', '27AAAAA0000A1Z2', '27', 'INR', false, NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO business_entity (business_entity_id, entity_type, first_name, last_name, legal_name, created_on, modified_on)
VALUES (1, 'INDIVIDUAL', 'Test', 'Subscriber', 'Test Subscriber', NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO chart_of_accounts (id, account_code, account_name, category, subtype, normal_balance, active, effective_from, created_on)
VALUES (1, '1150', 'Unbilled Receivables', 'ASSET', 'ACCOUNTS_RECEIVABLE', 'DEBIT', true, '2026-01-01', NOW()),
       (2, '4100', 'Usage Revenue', 'REVENUE', 'USAGE_REVENUE', 'CREDIT', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO finance_profile (finance_profile_id, business_entity_id, profile_type, profile_code, control_account_id,
                             currency_code, payment_term_days, credit_check_required, active, company_code, bill_cycle_day,
                             created_on, modified_on)
VALUES (11, 1, 'AR', 'AR-IND-INR-001', 1, 'INR', 15, false, true, 'PHOTON_MH', 1, NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO product (product_id, product_code, product_name, product_category, active, bundle, created_on, updated_on)
VALUES (1, 'POSTPAID_499', 'Postpaid 499', 'MOBILE', true, false, NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO charge_plan (charge_plan_id, product_id, plan_type, is_default, billing_cycle, currency, created_on, updated_on)
VALUES (1, 1, 'POSTPAID', true, 'MONTHLY', 'INR', NOW(), NOW()) ON CONFLICT DO NOTHING;
-- No fixed ids here: the app adds prices too, and would run into them.
INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on)
SELECT 1, t, 0.10, '2000-01-01', 'Demo price', 'seed', NOW() FROM unnest(ARRAY['VOICE', 'DATA', 'SMS']) t
WHERE NOT EXISTS (SELECT 1 FROM usage_rate r WHERE r.charge_plan_id = 1 AND r.usage_type = t);
INSERT INTO orders (order_id, order_number, business_entity_id, status, order_type, total_amount, created_on, updated_on)
VALUES (1, 'ORD-1', 1, 'PAID', 'POSTPAID', 0, NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO order_items (order_item_id, order_line_item_number, order_id, product_id, quantity, price, unit_price, charge_plan_type, created_on, updated_on)
VALUES (1, 'ORD-1-1', 1, 1, 1, 0, 0, 'POSTPAID', NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO contracts (contract_id, contract_number, business_entity_id, product_id, contract_start_date, contract_status,
                       order_item_id, charge_plan_id, subscriber_id, msisdn, finance_profile_id, created_on, updated_on)
VALUES (1, 'CON-1', 1, 1, '2026-01-01', 'ACTIVE', 1, 1, 'SUB-1001', '919800000001', 11, NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rules (id, posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES (1, 'USAGE_ACCRUAL', 'UNBILLED_REVENUE_ACCRUED', 'Rated usage not yet invoiced', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rule_lines (id, posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
VALUES (1, 1, 1, 'DEBIT', 10, '#AMOUNT', NOW()),
       (2, 1, 2, 'CREDIT', 20, '#AMOUNT', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
VALUES (1, 1, 2026, 12, 'OPEN', '2026-12-01 00:00:00', '2026-12-31 23:59:59', NOW()),
       (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW()) ON CONFLICT DO NOTHING;
-- Posting period policy for PHOTON_MH: the every-minute PostingBoundaryMonitorJob needs one per company
-- that has an open period, otherwise it logs "No active Posting Period Policy found" on every run.
INSERT INTO posting_period_policy (id, company_code, buffer_before_end_minutes, buffer_after_start_minutes,
                                   soft_close_after_minutes, hard_lock_after_days, allow_backdated_posting,
                                   allow_future_posting, effective_from, created_on)
VALUES (1, 'PHOTON_MH', 5, 10, 2880, 7, false, false, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
-- 2880 minutes = 2 days. The month-end bill run starts after midnight and posts into the month that just
-- ended, so the period must still be open then. Databases seeded before slice 3 have 0 here.
UPDATE posting_period_policy SET soft_close_after_minutes = 2880
WHERE id = 1 AND company_code = 'PHOTON_MH' AND soft_close_after_minutes = 0;

-- ---------------------------------------------------------------------------------------------
-- Slice 2 billing master data: AR and GST output accounts, the GST_STANDARD rate and the
-- INVOICE_GENERATED posting rule. The invoice journal moves the billed amount out of
-- Unbilled Receivables into Accounts Receivable and adds GST output. It does NOT credit 4100:
-- revenue was already booked by UNBILLED_REVENUE_ACCRUED when the usage was rated, and by the
-- rules of slice 10 below for the days of service.
-- ---------------------------------------------------------------------------------------------
INSERT INTO chart_of_accounts (id, account_code, account_name, category, subtype, normal_balance, active, effective_from, created_on)
VALUES (3, '1100', 'Accounts Receivable', 'ASSET', 'ACCOUNTS_RECEIVABLE', 'DEBIT', true, '2026-01-01', NOW()),
       (4, '2210', 'CGST Output', 'LIABILITY', 'TAX', 'CREDIT', true, '2026-01-01', NOW()),
       (5, '2220', 'SGST Output', 'LIABILITY', 'TAX', 'CREDIT', true, '2026-01-01', NOW()),
       (6, '2230', 'IGST Output', 'LIABILITY', 'TAX', 'CREDIT', true, '2026-01-01', NOW()),
       (7, '4200', 'Subscription Revenue', 'REVENUE', 'SUBSCRIPTION_REVENUE', 'CREDIT', true, '2026-01-01', NOW()),
       (8, '4300', 'One-off Fee Revenue', 'REVENUE', 'ONE_TIME_REVENUE', 'CREDIT', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
-- CGST and SGST apply together (9 + 9) for an intra-state supply; IGST (18) applies alone for
-- inter-state. Never add all three.
INSERT INTO taxes (tax_id, tax_code, tax_name, cgst_percentage, sgst_percentage, igst_percentage, is_active,
                   description, effective_from, created_on, updated_on)
VALUES (1, 'GST_STANDARD', 'GST 18% (telecom services)', 9, 9, 18, true,
        'Standard GST for telecom services, SAC 9984', '2026-01-01', NOW(), NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rules (id, posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES (2, 'USAGE_INVOICE', 'INVOICE_GENERATED', 'Invoice: unbilled to billed, plus GST output', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rule_lines (id, posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
VALUES (3, 2, 3, 'DEBIT', 10, '#AMOUNT + #TAX_AMOUNT', NOW()),
       (4, 2, 1, 'CREDIT', 20, '#AMOUNT', NOW()),
       (5, 2, 4, 'CREDIT', 30, '#CGST_AMOUNT', NOW()),
       (6, 2, 5, 'CREDIT', 31, '#SGST_AMOUNT', NOW()),
       (7, 2, 6, 'CREDIT', 32, '#IGST_AMOUNT', NOW()) ON CONFLICT DO NOTHING;
-- The billing account needs a place of supply to pick CGST+SGST vs IGST (27 = Maharashtra, same as PHOTON_MH).
UPDATE finance_profile SET place_of_supply_state_code = '27'
WHERE finance_profile_id = 11 AND place_of_supply_state_code IS NULL;
-- Its receivables account is 1100 (id 3). The row above is inserted before that account exists.
UPDATE finance_profile SET control_account_id = 3 WHERE finance_profile_id = 11 AND control_account_id = 1;

-- Slice 4: the credit note rule is the invoice rule with the sides swapped.
INSERT INTO posting_rules (id, posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES (3, 'USAGE_CREDIT_NOTE', 'CREDIT_NOTE_ISSUED', 'Credit note: billed back to unbilled, minus GST output', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rule_lines (id, posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
VALUES (8, 3, 1, 'DEBIT', 10, '#AMOUNT', NOW()),
       (9, 3, 4, 'DEBIT', 20, '#CGST_AMOUNT', NOW()),
       (10, 3, 5, 'DEBIT', 21, '#SGST_AMOUNT', NOW()),
       (11, 3, 6, 'DEBIT', 22, '#IGST_AMOUNT', NOW()),
       (12, 3, 3, 'CREDIT', 30, '#AMOUNT + #TAX_AMOUNT', NOW()) ON CONFLICT DO NOTHING;

-- Slice 8: a payment takes money off Accounts Receivable. A reversal needs no rule, it swaps the sides of the journal.
INSERT INTO chart_of_accounts (id, account_code, account_name, category, subtype, normal_balance, active, effective_from, created_on)
VALUES (9, '1010', 'Bank', 'ASSET', 'BANK', 'DEBIT', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rules (id, posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES (4, 'CUSTOMER_PAYMENT', 'PAYMENT_RECEIVED_POSTPAID', 'Payment: bank to receivables', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rule_lines (id, posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
VALUES (15, 4, 9, 'DEBIT', 10, '#AMOUNT', NOW()),
       (16, 4, 3, 'CREDIT', 20, '#AMOUNT', NOW()) ON CONFLICT DO NOTHING;

-- Slice 9: equity and expenses, which only journals by hand use, and the accounts that such a journal may use.
INSERT INTO chart_of_accounts (id, account_code, account_name, category, normal_balance, active, effective_from, created_on)
VALUES (10, '3000', 'Owner''s Capital', 'EQUITY', 'CREDIT', true, '2026-01-01', NOW()),
       (11, '5100', 'Office Rent', 'EXPENSE', 'DEBIT', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
UPDATE chart_of_accounts SET manual_posting = true WHERE account_code IN ('1010', '2210', '2220', '2230', '3000', '5100');

-- Slice 10: fees become revenue by the days of service and wait in Unbilled Receivables for their invoice, like usage.
-- What turns out not to be earned is taken back with the sides swapped.
INSERT INTO posting_rules (id, posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES (5, 'FEES_EARNED', 'REVENUE_RECOGNIZED_SUBSCRIPTION', 'Earned fees: unbilled to revenue', true, '2026-01-01', NOW()),
       (6, 'FEES_TAKEN_BACK', 'REVENUE_REVERSAL', 'Fees that were not earned: revenue to unbilled', true, '2026-01-01', NOW()) ON CONFLICT DO NOTHING;
INSERT INTO posting_rule_lines (id, posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
VALUES (17, 5, 1, 'DEBIT', 10, '#AMOUNT', NOW()),
       (18, 5, 7, 'CREDIT', 20, '#MONTHLY_FEE_AMOUNT', NOW()),
       (19, 5, 8, 'CREDIT', 21, '#ONE_OFF_FEE_AMOUNT', NOW()),
       (20, 6, 7, 'DEBIT', 10, '#MONTHLY_FEE_AMOUNT', NOW()),
       (21, 6, 8, 'DEBIT', 11, '#ONE_OFF_FEE_AMOUNT', NOW()),
       (22, 6, 1, 'CREDIT', 20, '#AMOUNT', NOW()) ON CONFLICT DO NOTHING;
