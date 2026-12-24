-- Upgrade of an EXISTING dev database for slice 6, and the last step after seeding a fresh one.
--   docker exec -i photon-postgres psql -v ON_ERROR_STOP=1 -U photon -d photon_erp < docs/demo/slice6-upgrade.sql
-- Restart the app afterwards: it keeps a block of customer and billing account ids in memory.
-- Safe to run more than once.

-- Step 1: the demo rows were inserted with fixed ids, which does not move the id counters. The first rows added
-- through the API would get the same ids and fail. Move every counter that is behind; never move one back.
DO $$
DECLARE
    t RECORD;
    highest BIGINT;
    last BIGINT;
    used BOOLEAN;
    step BIGINT;
BEGIN
    -- Identity columns: one id at a time.
    FOR t IN SELECT table_name, column_name,
                    pg_get_serial_sequence(quote_ident(table_name), column_name) AS seq
             FROM information_schema.columns
             WHERE table_schema = current_schema() AND is_identity = 'YES' LOOP
        EXECUTE format('SELECT COALESCE(MAX(%I), 0) FROM %I', t.column_name, t.table_name) INTO highest;
        EXECUTE format('SELECT last_value, is_called FROM %s', t.seq) INTO last, used;
        IF highest > last OR (highest = last AND NOT used) THEN
            PERFORM setval(t.seq, highest);
        END IF;
    END LOOP;

    -- Customers and billing accounts: Hibernate takes a block of ids per call. A value of n stands for the
    -- block that ENDS at n, so the next value must be a whole block past the highest id.
    FOR t IN SELECT * FROM (VALUES ('business_entity', 'business_entity_id', 'business_entity_seq'),
                                   ('finance_profile', 'finance_profile_id', 'finance_profile_seq'))
                           AS s(table_name, column_name, seq) LOOP
        EXECUTE format('SELECT COALESCE(MAX(%I), 0) FROM %I', t.column_name, t.table_name) INTO highest;
        EXECUTE format('SELECT last_value, is_called FROM %I', t.seq) INTO last, used;
        SELECT seqincrement INTO step FROM pg_sequence WHERE seqrelid = t.seq::regclass;
        IF highest > 0 AND last + (CASE WHEN used THEN step ELSE 0 END) < highest + step THEN
            PERFORM setval(t.seq, highest + step, false);
        END IF;
    END LOOP;
END $$;

-- Step 2: the demo billing account pointed at 1150 Unbilled Receivables. A billing account's receivables are 1100.
-- Nothing reads this column yet, so no amount changes.
UPDATE finance_profile SET control_account_id = (SELECT id FROM chart_of_accounts WHERE account_code = '1100')
WHERE profile_type = 'AR'
  AND control_account_id = (SELECT id FROM chart_of_accounts WHERE account_code = '1150')
  AND EXISTS (SELECT 1 FROM chart_of_accounts WHERE account_code = '1100');

-- Step 5: orders can now be ACTIVATED. The CHECK that Hibernate wrote for the old status values would refuse it.
ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_status_check;
