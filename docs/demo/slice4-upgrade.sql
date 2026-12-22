-- One-off upgrade of an EXISTING dev database for slice 4. A fresh database does not need it.
--   docker exec -i photon-postgres psql -U photon -d photon_erp < docs/demo/slice4-upgrade.sql
-- Safe to run more than once.

-- Step 1: messages rejected before slice 3 were saved with Spring's own text in front of the reason
-- ("Listener method 'public void ...' threw exception; "). Keep only the reason.
UPDATE rejected_usage
SET reason = regexp_replace(reason, '^Listener method .*? threw exception; ', '')
WHERE reason LIKE 'Listener method % threw exception; %';

-- Step 2: usage and invoices now store the date of their journal. Start the app once first: Hibernate
-- adds the two columns.
UPDATE mediated_usage m SET posting_date = j.posting_date
FROM journal_entries j WHERE j.id = m.journal_entry_id AND m.posting_date IS NULL;
UPDATE invoice i SET posting_date = j.posting_date
FROM journal_entries j WHERE j.id = i.journal_entry_id AND i.posting_date IS NULL;

-- Step 5: a conflicting resend used to raise a counter only. Give each such event one open conflict, without
-- content because it was never stored. Start the app once first: Hibernate creates the table.
INSERT INTO usage_conflict (source_system, source_event_id, payload_hash, received_on, status)
SELECT m.source_system, m.source_event_id, 'NOT_STORED', now(), 'OPEN'
FROM mediated_usage m
WHERE m.payload_mismatch_count > 0
  AND NOT EXISTS (SELECT 1 FROM usage_conflict c
                  WHERE c.source_system = m.source_system AND c.source_event_id = m.source_event_id);

-- Step 6: usage has versions now. Start the app once first: Hibernate adds the version column, and every
-- existing row becomes version 1. The unique key must include it, or no second version can be saved, and the
-- CHECK that Hibernate wrote for the old status values must go, or REVERSED is refused.
ALTER TABLE mediated_usage DROP CONSTRAINT IF EXISTS mediated_usage_status_check;
ALTER TABLE mediated_usage DROP CONSTRAINT IF EXISTS uk_mediated_usage_source;
ALTER TABLE mediated_usage ADD CONSTRAINT uk_mediated_usage_source UNIQUE (source_system, source_event_id, version);
