# ADR 0003: Usage is revenue on the day of use, not on the day of the invoice

Status: Accepted

## Context

A customer uses the service in October and gets the invoice at the end of the month. If revenue were booked with the invoice,
the books would show nothing until then, and usage lost before the invoice would go unnoticed.

## Decision

1. Each priced record is booked at once: debit 1150 Unbilled Receivables, credit 4100 Usage Revenue.
2. The invoice only moves the amount: debit 1100 Accounts Receivable, credit 1150, and credit the GST accounts. It books no
   revenue again.

## Consequences

- The balance of 1150 must equal all usage and earned fees that are not on an invoice. The reconciliation checks this, so
  lost or doubled usage shows up as an amount.
- There is one journal per usage record. A large operator would need to add them up per batch; this app does not do that.
