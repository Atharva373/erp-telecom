-- Extra master data for BillRunIntegrationTest, on top of usage-slice1-seed.sql.
-- Billing account 12 is in Karnataka (29) while PHOTON_MH is in Maharashtra (27), so it pays IGST.
-- Its cycle starts on the 15th, so it is never due on the same day as account 11 (cycle day 1).
INSERT INTO business_entity (business_entity_id, entity_type, first_name, last_name, legal_name, created_on, modified_on)
VALUES (2, 'INDIVIDUAL', 'Other', 'State', 'Other State Subscriber', NOW(), NOW());

INSERT INTO finance_profile (finance_profile_id, business_entity_id, profile_type, profile_code, control_account_id,
                             currency_code, payment_term_days, credit_check_required, active, company_code, bill_cycle_day,
                             place_of_supply_state_code, created_on, modified_on)
VALUES (12, 2, 'AR', 'AR-IND-INR-002', 3, 'INR', 15, false, true, 'PHOTON_MH', 15, '29', NOW(), NOW());

INSERT INTO orders (order_id, order_number, business_entity_id, status, order_type, total_amount, created_on, updated_on)
VALUES (2, 'ORD-2', 2, 'PAID', 'POSTPAID', 0, NOW(), NOW());

INSERT INTO order_items (order_item_id, order_line_item_number, order_id, product_id, quantity, price, unit_price, charge_plan_type, created_on, updated_on)
VALUES (2, 'ORD-2-1', 2, 1, 1, 0, 0, 'POSTPAID', NOW(), NOW());

INSERT INTO contracts (contract_id, contract_number, business_entity_id, product_id, contract_start_date, contract_status,
                       order_item_id, charge_plan_id, subscriber_id, msisdn, finance_profile_id, created_on, updated_on)
VALUES (2, 'CON-2', 2, 1, '2026-01-01', 'ACTIVE', 2, 1, 'SUB-2001', '919800000002', 12, NOW(), NOW());

INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
VALUES (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW());
