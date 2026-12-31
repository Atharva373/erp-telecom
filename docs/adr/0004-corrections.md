# ADR 0004: Nothing posted is ever changed

Status: Accepted

## Context

A charge can turn out to be wrong after it is in the books or even on an invoice. Editing the row would destroy the
record of what the customer was told and what was reported.

## Decision

1. A journal is corrected with a second journal that swaps its sides, at most once per journal.
2. A corrected usage record is a new version; the old one stays, marked REVERSED, with who asked and why.
3. A charge that is on an invoice is taken off with a credit note. The next bill run invoices the right amount.
4. Closed months stay closed. A correction or late usage for one is booked today.

## Consequences

- Every balance that was reported for a past day can still be explained.
- A correction needs more rows and more code than an update would.
