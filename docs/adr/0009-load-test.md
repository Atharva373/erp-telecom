# ADR 0009: A load test counts only when every charge is right

Status: Accepted

## Context

A number of records per second says little if some of them were lost or charged twice on the way. The usual tools measure requests
over HTTP, but usage arrives through Kafka and is finished only when its journal is posted.

## Decision

1. The project has its own small sender. It works out what every customer has to pay, sends the records, and compares each charge.
2. A run is OK only if every record is charged once, nothing is rejected and the reconciliation is BALANCED. Otherwise it fails,
   however fast it was.
3. Every 20th record is sent twice, often to another partition, so both copies can arrive at the same moment.
4. Three workers read usage, one for each partition. The key is the subscriber, so the usage of one subscription stays in order.
5. A database session no longer stays open for a whole web request (`spring.jpa.open-in-view=false`).
6. It is run by hand. Times on a shared build server change too much to fail a push.

## Consequences

- The first runs, on a cloud machine with 4 processors: about 200 records per second with one worker, and
  about 500 with three (491 and 555).
- The first run also showed that the bill run got slower with every customer, because one session kept every row it had read. For
  1,000 customers it took 9 minutes, and 10 seconds after decision 5. No test with two customers can show that.
- Pages that read a row after their transaction has ended now fail. A test opens every page that reads.
- More speed needs more partitions, or several records in one commit. The second makes a crash harder to reason about, so it waits
  until it is needed.
