# ADR 0002: Usage is saved and priced before it is posted

Status: Accepted

## Context

A network switch sends one message per call, data session or SMS over Kafka. Kafka may deliver a message more than once,
messages can be malformed, and the app can stop between two steps.

## Decision

1. Each record goes into its own table first, with its price, unique by source system and event id. Then its journal is
   posted, and the record is marked POSTED. These are separate transactions.
2. A record found again continues from where it stopped, so a second delivery charges nothing and a crash loses nothing.
3. A hash of the fields that change the charge shows whether a resend has other content. The first content stays, and the
   difference is listed for a person.
4. A message that can never work goes to a dead-letter topic at once, a temporary failure after three retries, so one bad
   message does not hold up the others. Rejected messages are kept in the database and can be sent again.

## Consequences

- No distributed transaction between Kafka and the database is needed.
- A record can be priced but not posted yet. The reconciliation reports it when it stays that way, and a retry posts it.
