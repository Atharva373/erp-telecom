-- One-off upgrade of an EXISTING dev database: tax rates move from double precision to numeric(6,3).
-- A fresh database or a Testcontainers run does not need it.
--   Get-Content docs/demo/tax-rates-numeric-upgrade.sql | docker exec -i photon-postgres psql -U photon -d photon_erp
-- Why: TaxEntity now maps the rates as BigDecimal, and ddl-auto=update never changes an existing column's type.
-- Rounding to 3 places turns a stored 8.999999999 back into 9.000. Safe to run more than once.

ALTER TABLE taxes
    ALTER COLUMN cgst_percentage TYPE numeric(6,3) USING round(cgst_percentage::numeric, 3),
    ALTER COLUMN sgst_percentage TYPE numeric(6,3) USING round(sgst_percentage::numeric, 3),
    ALTER COLUMN igst_percentage TYPE numeric(6,3) USING round(igst_percentage::numeric, 3);
