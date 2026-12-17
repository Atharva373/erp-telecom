# ADR 0001: Idempotent posting of accounting events

Status: Accepted (pending local test run)
Date: 2026-12-09

## Context

Billing events (invoice issued, payment received) reach the accounting engine through
`AccountingService.process()`. Any delivery mechanism we add (HTTP retry, scheduled job
re-run, message redelivery, a user double-clicking) can deliver the same event twice.
Before this change every delivery created a new journal, so one invoice could hit the
ledger twice and receivables would be overstated.

## Decision

1. **Key.** Each journal stores `idempotency_key = companyCode:eventType:sourceTransactionId`
   (e.g. `PHOTON_MH:AR_INVOICE:INV-1001`). A caller may pass its own key in `PostingContext`;
   the derived key is the default.
   - `eventType` is in the key so issuing and cancelling the same invoice are separate postings.
   - `companyCode` is in the key because document numbers are only unique per company.
2. **Database enforces it.** Unique constraint `uk_journal_entries_idempotency_key` on
   `journal_entries.idempotency_key`. The column is nullable; MySQL permits many NULLs
   under a unique index, so legacy rows and un-keyed callers are unaffected.
3. **Service flow** (`AccountingService.process`, not transactional itself):
   - Look up the key. If found, return the existing journal as `PostingResult.duplicate`.
   - Else call `PostingEngine.post()` (owns the transaction).
   - If the insert fails with `DataIntegrityViolationException`, re-read by key. If a row now
     exists, a concurrent delivery won the race: return it as a duplicate. If not, rethrow.
4. Reversals use key `REVERSAL:<originalJournalId>`, so a journal can be reversed at most once
   even under concurrent requests.

## Why not only a "check then insert" in Java?

Two requests can both run the check before either inserts (time-of-check to time-of-use race).
Only the unique index serialises them: InnoDB makes the second insert wait on the first
transaction's lock, then fails it once the first commits.

## Consequences

- Replays are safe and return the same journal, so callers can retry freely.
- `process()` must not be called inside an outer transaction: the failed insert would mark that
  transaction rollback-only and the duplicate path could not recover. This constrains step 3
  (invoice -> posting).
- **Not handled yet:** same key with a different payload (e.g. a different amount) is treated as
  a plain duplicate. Detecting it needs a stored payload hash; deferred to the reconciliation
  report.
- `ddl-auto=update` is expected to add the column and index. Verify with
  `SHOW INDEX FROM journal_entries WHERE Key_name = 'uk_journal_entries_idempotency_key';`
  A proper migration tool (Flyway) would make this explicit; out of scope for this step.
