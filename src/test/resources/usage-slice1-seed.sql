-- Minimal master data for the slice 1 integration test (fresh Testcontainers PostgreSQL).
-- One company, one customer with one postpaid contract on a 0.10 INR/second voice rate,
-- the two GL accounts, the UNBILLED_REVENUE_ACCRUED posting rule and an open December 2026 period.

INSERT INTO companies (company_id, company_code, company_name, state_code, currency_code, parent, created_on, updated_on)
VALUES (1, 'PHOTON_MH', 'Photon Networks LLP - Maharashtra', '27', 'INR', false, NOW(), NOW());

INSERT INTO business_entity (business_entity_id, entity_type, first_name, last_name, legal_name, created_on, modified_on)
VALUES (1, 'INDIVIDUAL', 'Test', 'Subscriber', 'Test Subscriber', NOW(), NOW());

INSERT INTO chart_of_accounts (id, account_code, account_name, category, subtype, normal_balance, active, effective_from, created_on)
VALUES (1, '1150', 'Unbilled Receivables', 'ASSET', 'ACCOUNTS_RECEIVABLE', 'DEBIT', true, '2026-01-01', NOW()),
       (2, '4100', 'Usage Revenue', 'REVENUE', 'USAGE_REVENUE', 'CREDIT', true, '2026-01-01', NOW());

INSERT INTO finance_profile (finance_profile_id, business_entity_id, profile_type, profile_code, control_account_id,
                             currency_code, payment_term_days, credit_check_required, active, company_code, bill_cycle_day,
                             created_on, modified_on)
VALUES (11, 1, 'AR', 'AR-IND-INR-001', 1, 'INR', 15, false, true, 'PHOTON_MH', 1, NOW(), NOW());

INSERT INTO product (product_id, product_code, product_name, product_category, active, bundle, created_on, updated_on)
VALUES (1, 'POSTPAID_499', 'Postpaid 499', 'MOBILE', true, false, NOW(), NOW());

INSERT INTO charge_plan (charge_plan_id, product_id, plan_type, rate_per_unit, is_default, billing_cycle, currency, created_on, updated_on)
VALUES (1, 1, 'POSTPAID', 0.100000, true, 'MONTHLY', 'INR', NOW(), NOW());

INSERT INTO orders (order_id, order_number, business_entity_id, status, order_type, total_amount, created_on, updated_on)
VALUES (1, 'ORD-1', 1, 'PAID', 'POSTPAID', 0, NOW(), NOW());

INSERT INTO order_items (order_item_id, order_line_item_number, order_id, product_id, quantity, price, unit_price, charge_plan_type, created_on, updated_on)
VALUES (1, 'ORD-1-1', 1, 1, 1, 0, 0, 'POSTPAID', NOW(), NOW());

INSERT INTO contracts (contract_id, contract_number, business_entity_id, product_id, contract_start_date, contract_status,
                       order_item_id, charge_plan_id, subscriber_id, msisdn, finance_profile_id, created_on, updated_on)
VALUES (1, 'CON-1', 1, 1, '2026-01-01', 'ACTIVE', 1, 1, 'SUB-1001', '919800000001', 11, NOW(), NOW());

INSERT INTO posting_rules (id, posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES (1, 'USAGE_ACCRUAL', 'UNBILLED_REVENUE_ACCRUED', 'Rated usage not yet invoiced', true, '2026-01-01', NOW());

INSERT INTO posting_rule_lines (id, posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
VALUES (1, 1, 1, 'DEBIT', 10, '#AMOUNT', NOW()),
       (2, 1, 2, 'CREDIT', 20, '#AMOUNT', NOW());

INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
VALUES (1, 1, 2026, 12, 'OPEN', '2026-12-01 00:00:00', '2026-12-31 23:59:59', NOW());
