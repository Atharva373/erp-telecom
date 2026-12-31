# ADR 0005: Prices have a start date and are never edited

Status: Accepted

## Context

A price change must not alter what was already charged, and usage can arrive days after it happened.

## Decision

1. A price belongs to a plan and a usage type and has a first day. The price of a record is the one that was valid on the day
   of use, not on the day it arrived.
2. A price entered late does not change anything by itself. The answer lists the charges it affects, and a person starts
   their correction. Each is corrected like any other charge ([ADR 0004](0004-corrections.md)).

## Consequences

- An invoice shows one line per price when the price changed inside a month.
- Charges that are already on an invoice are only listed, because a person should decide on each credit note.
