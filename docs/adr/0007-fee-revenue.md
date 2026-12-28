# ADR 0007: Fees are revenue over the days of service

Status: Accepted

## Context

A monthly fee can start in the middle of a month, and a bill cycle can cross the end of a month. The invoice date says
little about when the service was given.

## Decision

1. A monthly fee is earned by the days of service and booked at each month end and at each bill run, to 1150 Unbilled Receivables.
   The invoice then takes it out, as it does with usage.
2. There is one rule: what is earned up to a day, minus what is booked, is the amount to book. It can be negative, for example
   after a termination that was entered late.
3. A one-off fee is earned on the first day of service.

## Consequences

- Running the calculation twice books nothing the second time.
- Rounding cannot leave a difference: each part is the total up to its last day minus the parts before it.
- Whether a one-off fee may count on the first day depends on Ind AS 115. An accountant should confirm this.
