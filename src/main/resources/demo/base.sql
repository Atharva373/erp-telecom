-- What a company needs before it can sell and bill, for the demo profile only. DemoData runs this once, on an empty
-- database, and adds the posting periods around today. The ids come from the database, so nothing here has a fixed id.
-- docs/demo/usage-demo-seed.sql has the same accounts and rules for a developer's database.

INSERT INTO companies (company_code, company_name, document_prefix, address_line1, city, pin_code, gst_number,
                       state_code, currency_code, parent, fiscal_year_start_month,
                       created_on, updated_on, created_by)
VALUES ('PHOTON_MH', 'Photon Networks LLP - Maharashtra', 'MH', '1 Example Road', 'Mumbai', '400001', '27AAAAA0000A1Z2', '27', 'INR', false, 4, NOW(), NOW(), 'demo');

INSERT INTO chart_of_accounts (account_code, account_name, category, subtype, normal_balance, active, manual_posting,
                               effective_from, created_on)
VALUES ('1010', 'Bank', 'ASSET', 'BANK', 'DEBIT', true, true, '2020-01-01', NOW()),
       ('1100', 'Accounts Receivable', 'ASSET', 'ACCOUNTS_RECEIVABLE', 'DEBIT', true, false, '2020-01-01', NOW()),
       ('1150', 'Unbilled Receivables', 'ASSET', 'ACCOUNTS_RECEIVABLE', 'DEBIT', true, false, '2020-01-01', NOW()),
       ('2210', 'CGST Output', 'LIABILITY', 'TAX', 'CREDIT', true, true, '2020-01-01', NOW()),
       ('2220', 'SGST Output', 'LIABILITY', 'TAX', 'CREDIT', true, true, '2020-01-01', NOW()),
       ('2230', 'IGST Output', 'LIABILITY', 'TAX', 'CREDIT', true, true, '2020-01-01', NOW()),
       ('3000', 'Owner''s Capital', 'EQUITY', NULL, 'CREDIT', true, true, '2020-01-01', NOW()),
       ('4100', 'Usage Revenue', 'REVENUE', 'USAGE_REVENUE', 'CREDIT', true, false, '2020-01-01', NOW()),
       ('4200', 'Subscription Revenue', 'REVENUE', 'SUBSCRIPTION_REVENUE', 'CREDIT', true, false, '2020-01-01', NOW()),
       ('4300', 'One-off Fee Revenue', 'REVENUE', 'ONE_TIME_REVENUE', 'CREDIT', true, false, '2020-01-01', NOW()),
       ('5100', 'Office Rent', 'EXPENSE', NULL, 'DEBIT', true, true, '2020-01-01', NOW());

INSERT INTO posting_rules (posting_rule_code, event_type, description, active, effective_from, created_on)
VALUES ('USAGE_ACCRUAL', 'UNBILLED_REVENUE_ACCRUED', 'Rated usage not yet invoiced', true, '2020-01-01', NOW()),
       ('FEES_EARNED', 'REVENUE_RECOGNIZED_SUBSCRIPTION', 'Earned fees: unbilled to revenue', true, '2020-01-01', NOW()),
       ('FEES_TAKEN_BACK', 'REVENUE_REVERSAL', 'Fees that were not earned: revenue to unbilled', true, '2020-01-01', NOW()),
       ('USAGE_INVOICE', 'INVOICE_GENERATED', 'Invoice: unbilled to billed, plus GST output', true, '2020-01-01', NOW()),
       ('USAGE_CREDIT_NOTE', 'CREDIT_NOTE_ISSUED', 'Credit note: billed back to unbilled, minus GST output', true, '2020-01-01', NOW()),
       ('CUSTOMER_PAYMENT', 'PAYMENT_RECEIVED_POSTPAID', 'Payment: bank to receivables', true, '2020-01-01', NOW());

INSERT INTO posting_rule_lines (posting_rule_id, account_id, entry_type, sort_order, amount_expression, created_on)
SELECT r.id, c.id, n.side, n.sort_order, n.expression, NOW()
FROM (VALUES ('USAGE_ACCRUAL', '1150', 'DEBIT', 10, '#AMOUNT'),
             ('USAGE_ACCRUAL', '4100', 'CREDIT', 20, '#AMOUNT'),
             ('FEES_EARNED', '1150', 'DEBIT', 10, '#AMOUNT'),
             ('FEES_EARNED', '4200', 'CREDIT', 20, '#MONTHLY_FEE_AMOUNT'),
             ('FEES_EARNED', '4300', 'CREDIT', 21, '#ONE_OFF_FEE_AMOUNT'),
             ('FEES_TAKEN_BACK', '4200', 'DEBIT', 10, '#MONTHLY_FEE_AMOUNT'),
             ('FEES_TAKEN_BACK', '4300', 'DEBIT', 11, '#ONE_OFF_FEE_AMOUNT'),
             ('FEES_TAKEN_BACK', '1150', 'CREDIT', 20, '#AMOUNT'),
             ('USAGE_INVOICE', '1100', 'DEBIT', 10, '#AMOUNT + #TAX_AMOUNT'),
             ('USAGE_INVOICE', '1150', 'CREDIT', 20, '#AMOUNT'),
             ('USAGE_INVOICE', '2210', 'CREDIT', 30, '#CGST_AMOUNT'),
             ('USAGE_INVOICE', '2220', 'CREDIT', 31, '#SGST_AMOUNT'),
             ('USAGE_INVOICE', '2230', 'CREDIT', 32, '#IGST_AMOUNT'),
             ('USAGE_CREDIT_NOTE', '1150', 'DEBIT', 10, '#AMOUNT'),
             ('USAGE_CREDIT_NOTE', '2210', 'DEBIT', 20, '#CGST_AMOUNT'),
             ('USAGE_CREDIT_NOTE', '2220', 'DEBIT', 21, '#SGST_AMOUNT'),
             ('USAGE_CREDIT_NOTE', '2230', 'DEBIT', 22, '#IGST_AMOUNT'),
             ('USAGE_CREDIT_NOTE', '1100', 'CREDIT', 30, '#AMOUNT + #TAX_AMOUNT'),
             ('CUSTOMER_PAYMENT', '1010', 'DEBIT', 10, '#AMOUNT'),
             ('CUSTOMER_PAYMENT', '1100', 'CREDIT', 20, '#AMOUNT')) AS n(rule, account, side, sort_order, expression)
JOIN posting_rules r ON r.posting_rule_code = n.rule
JOIN chart_of_accounts c ON c.account_code = n.account;

INSERT INTO taxes (tax_code, tax_name, cgst_percentage, sgst_percentage, igst_percentage, is_active, description,
                   effective_from, created_on, updated_on)
VALUES ('GST_STANDARD', 'GST 18% (telecom services)', 9, 9, 18, true,
        'Standard GST for telecom services, SAC 9984', '2020-01-01', NOW(), NOW());

-- Real companies close a month after days. Here a month stays open for 100 days, so that the demo can book its story
-- in the last two months and a visitor can add to it.
INSERT INTO posting_period_policy (company_code, buffer_before_end_minutes, buffer_after_start_minutes,
                                   soft_close_after_minutes, hard_lock_after_days, allow_backdated_posting,
                                   allow_future_posting, effective_from, created_on)
VALUES ('PHOTON_MH', 0, 0, 144000, 110, false, false, '2020-01-01', NOW());
