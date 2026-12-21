-- One-off upgrade of an EXISTING dev database (created by Hibernate ddl-auto=update before slice 2 step 2).
-- A fresh database or a Testcontainers run does not need it.
--   docker exec -i photon-postgres psql -U photon -d photon_erp < docs/demo/slice2-step2-upgrade.sql
-- Why: ddl-auto=update adds new tables and columns but never changes an existing column's type, NOT NULL
-- or CHECK constraint. Hibernate 6 writes a CHECK listing the enum values it knew at creation time, so a
-- new value (BILLED, ISSUED, POSTED) would be rejected by the database. Safe to run more than once.

-- mediated_usage.status: allow BILLED (the CHECK only knew RATED, POSTED, ZERO_RATED).
ALTER TABLE mediated_usage DROP CONSTRAINT IF EXISTS mediated_usage_status_check;

-- invoice.status: was an ORDINAL smallint with CHECK (status between 0 and 6). Convert to the enum name.
ALTER TABLE invoice DROP CONSTRAINT IF EXISTS invoice_status_check;
DO $$
BEGIN
    IF (SELECT data_type FROM information_schema.columns
        WHERE table_name = 'invoice' AND column_name = 'status') = 'smallint' THEN
        ALTER TABLE invoice ALTER COLUMN status TYPE varchar(20)
            USING (ARRAY['CREATED','DRAFT','FAILED','DUE','OVERDUE','PAID','CANCELLED'])[status + 1];
    END IF;
END $$;

-- invoice.order_id: usage invoices have no order.
ALTER TABLE invoice ALTER COLUMN order_id DROP NOT NULL;
