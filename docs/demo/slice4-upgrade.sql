-- One-off upgrade of an EXISTING dev database for slice 4. A fresh database does not need it.
--   docker exec -i photon-postgres psql -U photon -d photon_erp < docs/demo/slice4-upgrade.sql
-- Safe to run more than once.

-- Step 1: messages rejected before slice 3 were saved with Spring's own text in front of the reason
-- ("Listener method 'public void ...' threw exception; "). Keep only the reason.
UPDATE rejected_usage
SET reason = regexp_replace(reason, '^Listener method .*? threw exception; ', '')
WHERE reason LIKE 'Listener method % threw exception; %';
