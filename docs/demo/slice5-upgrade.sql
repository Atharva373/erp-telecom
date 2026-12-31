-- One-off upgrade of an EXISTING dev database for slice 5. A fresh database does not need it.
--   docker exec -i photon-postgres psql -v ON_ERROR_STOP=1 -U photon -d photon_erp < docs/demo/slice5-upgrade.sql
-- Start the app once first: Hibernate creates usage_rate and adds mediated_usage.usage_rate_id. Usage that
-- arrives before this script has run is rejected for having no price; replay it afterwards.
-- Run it again after step 4, before the next bill run.
-- Safe to run more than once. Each block happens completely or not at all.

-- Step 1: a plan's single price becomes one price per usage type, valid from before any usage, so nothing
-- already charged changes. Then the old column goes, which leaves one place to look for a price.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema() AND table_name = 'charge_plan' AND column_name = 'rate_per_unit') THEN
        INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on)
        SELECT p.charge_plan_id, t.usage_type, p.rate_per_unit, DATE '2000-01-01',
               'Copied from charge_plan.rate_per_unit', 'slice5-upgrade', now()
        FROM charge_plan p CROSS JOIN unnest(ARRAY['VOICE', 'DATA', 'SMS']) AS t(usage_type)
        WHERE p.rate_per_unit IS NOT NULL
          AND NOT EXISTS (SELECT 1 FROM usage_rate r
                          WHERE r.charge_plan_id = p.charge_plan_id AND r.usage_type = t.usage_type);
        ALTER TABLE charge_plan DROP COLUMN rate_per_unit;
    END IF;
END $$;

-- Point existing usage at the price it was charged. A row whose rate is not the price of its day stays empty.
UPDATE mediated_usage m SET usage_rate_id = price.id
FROM (SELECT u.id AS usage_id, r.id, r.rate_per_unit
      FROM mediated_usage u
      JOIN contracts c ON c.contract_id = u.contract_id
      CROSS JOIN LATERAL (SELECT * FROM usage_rate x
                          WHERE x.charge_plan_id = c.charge_plan_id AND x.usage_type = u.usage_type
                            AND x.effective_from <= CAST(u.occurred_at AT TIME ZONE 'Asia/Kolkata' AS date)
                          ORDER BY x.effective_from DESC, x.id DESC LIMIT 1) r
      WHERE u.usage_rate_id IS NULL) price
WHERE m.id = price.usage_id AND m.rate_per_unit = price.rate_per_unit;

-- Step 4: an invoice line shows the usage price, which can have 6 decimals. The column kept only 2, and
-- Hibernate never changes the type of an existing column. Stored values stay the same.
ALTER TABLE invoice_items ALTER COLUMN unit_price TYPE numeric(19,6);
