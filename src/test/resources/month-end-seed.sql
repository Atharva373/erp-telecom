-- For MonthEndCloseIntegrationTest, on top of usage-slice1-seed.sql.
-- PHOTON_KA sorts first (earlier period_end) and has no policy on purpose.
INSERT INTO companies (company_id, company_code, company_name, document_prefix, address_line1, city, pin_code, gst_number,
                       state_code, currency_code, parent, created_on, updated_on)
VALUES (2, 'PHOTON_KA', 'Photon Networks LLP - Karnataka', 'KA', '2 Example Street', 'Bengaluru', '560001', '29AAAAA0000A1ZY', '29', 'INR', false, NOW(), NOW());

INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
VALUES (90, 1, 2030, 12, 'OPEN', '2030-12-01 00:00:00', '2030-12-31 23:59:59', NOW()),
       (91, 2, 2030, 12, 'OPEN', '2030-12-01 00:00:00', '2030-12-31 23:59:58', NOW());

INSERT INTO posting_period_policy (id, company_code, buffer_before_end_minutes, buffer_after_start_minutes,
                                   soft_close_after_minutes, hard_lock_after_days, allow_backdated_posting,
                                   allow_future_posting, effective_from, created_on)
VALUES (1, 'PHOTON_MH', 5, 10, 2880, 7, false, false, '2026-01-01', NOW());
