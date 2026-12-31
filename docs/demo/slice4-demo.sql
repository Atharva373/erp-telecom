-- For the demo at the end of slice 4: the missing contract that makes demo-unknown-1 chargeable. Needs
-- usage-demo-seed.sql. Safe to run more than once.
--   docker exec -i photon-postgres psql -U photon -d photon_erp < docs/demo/slice4-demo.sql
-- Then: replay demo-unknown-1, correct demo-001 with a credit note, dismiss its old conflict (its content was
-- never stored, so the correction cannot close it), and reconcile as of 2026-12-31: no findings are left.
INSERT INTO contracts (contract_id, contract_number, business_entity_id, product_id, contract_start_date, contract_status,
                       order_item_id, charge_plan_id, subscriber_id, msisdn, finance_profile_id, created_on, updated_on)
VALUES (2, 'CON-2', 1, 1, '2026-01-01', 'ACTIVE', 1, 1, 'SUB-UNKNOWN', '919800000009', 11, NOW(), NOW())
ON CONFLICT DO NOTHING;
