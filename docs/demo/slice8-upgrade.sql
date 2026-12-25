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
