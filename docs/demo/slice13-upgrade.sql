-- Takes over a database that Hibernate made, so that Flyway can go on with it (slice 13, ADR 0010). Once, and only for a
-- database from before 2027. A new one does not need it.
--
--   1. Back it up. Stop the app. All earlier scripts of this folder have been run, and the app of slice 12 has been started once.
--   2. Run this script. It changes everything or nothing.
--   3. Start the new app ONCE with SPRING_FLYWAY_BASELINE_ON_MIGRATE=true and SPRING_FLYWAY_BASELINE_VERSION=1. That marks the
--      database as having file 1. Remove both settings afterwards.
BEGIN;

DO $$
DECLARE
    r RECORD;
    wrong RECORD;
    filled BOOLEAN;
BEGIN
    IF to_regclass('flyway_schema_history') IS NOT NULL THEN
        RAISE EXCEPTION 'Flyway knows this database already. There is nothing to do';
    END IF;
    IF to_regclass('earned_fee') IS NULL OR to_regclass('payment_number_seq') IS NULL THEN
        RAISE EXCEPTION 'This database is older than slice 12. Start the app of slice 12 once and run the earlier scripts first';
    END IF;

    -- Columns that the code no longer has. Data in them stays; the app does not mind.
    FOR r IN SELECT * FROM (VALUES ('invoice', 'order_id'), ('invoice_items', 'order_item_id')) AS old(tab, col) LOOP
        IF EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = current_schema() AND table_name = r.tab AND column_name = r.col) THEN
            EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I WHERE %I IS NOT NULL)', r.tab, r.col) INTO filled;
            IF filled THEN
                RAISE NOTICE 'The old column %.% has data and stays', r.tab, r.col;
            ELSE
                EXECUTE format('ALTER TABLE %I DROP COLUMN %I', r.tab, r.col);
            END IF;
        END IF;
    END LOOP;

    -- Allowed values. Earlier scripts removed these lists, or they are too short.
    FOR r IN SELECT * FROM (VALUES
            ('invoice', 'status', ARRAY[
                'CREATED', 'DRAFT', 'FAILED', 'DUE', 'OVERDUE', 'PAID', 'CANCELLED', 'ISSUED', 'POSTED']),
            ('journal_entries', 'event_type', ARRAY[
                'PAYMENT_RECEIVED_PREPAID', 'PAYMENT_RECEIVED_POSTPAID', 'PAYMENT_REVERSED', 'REFUND_PROCESSED',
                'SECURITY_DEPOSIT_RECEIVED', 'INVOICE_GENERATED', 'INVOICE_CANCELLED', 'INVOICE_ISSUED',
                'INVOICE_SENT', 'REVENUE_RECOGNIZED_SUBSCRIPTION', 'REVENUE_RECOGNIZED_USAGE',
                'REVENUE_RECOGNIZED_ONE_TIME', 'REVENUE_REVERSAL', 'USAGE_RATED_PREPAID', 'USAGE_RATED_POSTPAID',
                'UNBILLED_REVENUE_ACCRUED', 'UNBILLED_REVENUE_REVERSED', 'CREDIT_NOTE_ISSUED', 'DEBIT_NOTE_ISSUED',
                'DISCOUNT_APPLIED', 'WAIVER_GRANTED', 'BAD_DEBT_WRITTEN_OFF', 'LATE_FEE_APPLIED',
                'DUNNING_FEE_APPLIED', 'TAX_RECORDED', 'TAX_ADJUSTED', 'TAX_PAID_TO_AUTHORITY',
                'WALLET_EXPIRED_BREAKAGE', 'WALLET_TOPUP_ADJUSTED', 'INVENTORY_SOLD', 'ASSET_CAPITALIZED',
                'ASSET_DEPRECIATED', 'PERIOD_ACCRUAL_POSTED', 'PERIOD_ACCRUAL_REVERSED', 'REVREC_DEFERRED',
                'REVREC_ACCRUED', 'AR_INVOICE', 'PERIOD_CLOSED', 'MANUAL_JOURNAL']),
            ('posting_rules', 'event_type', ARRAY[
                'PAYMENT_RECEIVED_PREPAID', 'PAYMENT_RECEIVED_POSTPAID', 'PAYMENT_REVERSED', 'REFUND_PROCESSED',
                'SECURITY_DEPOSIT_RECEIVED', 'INVOICE_GENERATED', 'INVOICE_CANCELLED', 'INVOICE_ISSUED',
                'INVOICE_SENT', 'REVENUE_RECOGNIZED_SUBSCRIPTION', 'REVENUE_RECOGNIZED_USAGE',
                'REVENUE_RECOGNIZED_ONE_TIME', 'REVENUE_REVERSAL', 'USAGE_RATED_PREPAID', 'USAGE_RATED_POSTPAID',
                'UNBILLED_REVENUE_ACCRUED', 'UNBILLED_REVENUE_REVERSED', 'CREDIT_NOTE_ISSUED', 'DEBIT_NOTE_ISSUED',
                'DISCOUNT_APPLIED', 'WAIVER_GRANTED', 'BAD_DEBT_WRITTEN_OFF', 'LATE_FEE_APPLIED',
                'DUNNING_FEE_APPLIED', 'TAX_RECORDED', 'TAX_ADJUSTED', 'TAX_PAID_TO_AUTHORITY',
                'WALLET_EXPIRED_BREAKAGE', 'WALLET_TOPUP_ADJUSTED', 'INVENTORY_SOLD', 'ASSET_CAPITALIZED',
                'ASSET_DEPRECIATED', 'PERIOD_ACCRUAL_POSTED', 'PERIOD_ACCRUAL_REVERSED', 'REVREC_DEFERRED',
                'REVREC_ACCRUED', 'AR_INVOICE', 'PERIOD_CLOSED', 'MANUAL_JOURNAL']),
            ('mediated_usage', 'status', ARRAY[
                'RATED','POSTED','ZERO_RATED','BILLED','REVERSED']),
            ('orders', 'status', ARRAY[
                'CREATED','ACTIVATED','PENDING','PAID','CANCELLED','VOID']),
            ('reconciliation_finding', 'check_code', ARRAY[
                'C1_REJECTED_USAGE', 'C2_RATING', 'C3_CONFLICTING_PAYLOAD', 'C4_RATED_NOT_POSTED',
                'C5_USAGE_JOURNAL', 'C6_POSTED_NOT_BILLED', 'C7_INVOICE_USAGE', 'C8_INVOICE_JOURNAL',
                'C9_UNBILLED_BALANCE', 'C10_FEES', 'C11_FEE_REVENUE', 'C12_PAYMENT_JOURNAL',
                'C13_RECEIVABLES_BALANCE', 'C14_PAYMENT_USE', 'C15_LEDGER', 'C16_EARNED_FEES'])
        ) AS list(tab, col, allowed) LOOP
        FOR wrong IN EXECUTE format('SELECT %1$I AS value, COUNT(*) AS n FROM %2$I WHERE NOT %1$I = ANY ($1) GROUP BY 1',
                                    r.col, r.tab) USING r.allowed LOOP
            RAISE EXCEPTION '%.% has the value % in % row(s), which the code does not know. Nothing was changed',
                r.tab, r.col, wrong.value, wrong.n;
        END LOOP;
        EXECUTE format('ALTER TABLE %1$I DROP CONSTRAINT IF EXISTS %2$I, ADD CONSTRAINT %2$I CHECK (%3$I IN (%4$s))',
                       r.tab, r.tab || '_' || r.col || '_check', r.col,
                       (SELECT string_agg(quote_literal(a), ', ') FROM unnest(r.allowed) AS a));
    END LOOP;

    -- Hibernate made up names like fk1r18npkrnl49mqnr2rr4tx9fy. File 1 has readable ones, and later files use them.
    FOR r IN SELECT c.relname AS tab, o.conname AS old, o.contype, a.attname AS col
             FROM pg_constraint o
             JOIN pg_class c ON c.oid = o.conrelid
             JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum = o.conkey[1]
             WHERE c.relnamespace = current_schema()::regnamespace AND o.contype IN ('u', 'f')
               AND array_length(o.conkey, 1) = 1 AND o.conname ~ '^(uk|fk)[0-9a-z]{20,}$' LOOP
        EXECUTE format('ALTER TABLE %I RENAME CONSTRAINT %I TO %I', r.tab, r.old,
                       CASE r.contype WHEN 'u' THEN 'uk_' ELSE 'fk_' END || r.tab || '_' || r.col);
    END LOOP;
END $$;

COMMIT;
