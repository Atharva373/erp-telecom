# ADR 0008: A separate check compares the books with their sources

Status: Accepted

## Context

Tests show that the code works on the cases somebody thought of. They do not show that last night's invoices and journals agree.

## Decision

1. Sixteen checks compare usage, prices, invoices, fees, payments and journals with each other, in SQL and not with the code that
   made the rows.
2. All checks of a run see the same moment of the database.
3. A run reports and repairs nothing. A check that could not run makes the run FAILED, never BALANCED.

## Consequences

- A mistake in the billing code is found by something that does not share it.
- A new feature needs a new check. The demo itself refuses to start when its books do not balance.
