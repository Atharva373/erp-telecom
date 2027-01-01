# PhotonERP

[![tests](https://github.com/Atharva373/erp-telecom/actions/workflows/tests.yml/badge.svg)](https://github.com/Atharva373/erp-telecom/actions/workflows/tests.yml)

A billing and accounting backend for a telecom company. It takes calls, data and SMS from the network, prices them, mails
monthly GST invoices as PDFs, matches payments, and keeps double-entry books. Then it checks that the books agree with the
usage they came from.

Java 17, Spring Boot 3.5, PostgreSQL 17, Kafka. One application, REST API only.

```mermaid
flowchart LR
    N[Network switch] -->|Kafka| U[Usage<br/>no duplicates, priced<br/>by the day of use]
    U -.->|malformed| D[Rejected messages<br/>repair and resend]
    C[Customer, order,<br/>subscription] --> U
    C --> B[Bill run<br/>fees, usage, GST]
    U --> B
    B --> M[PDF and mail<br/>with retries]
    B --> P[Payments<br/>oldest invoice first]
    U -->|journal| L[(Ledger)]
    B -->|journal| L
    P -->|journal| L
    L --> R[Trial balance,<br/>profit and loss,<br/>balance sheet]
    X[Reconciliation<br/>16 checks] --- L
```

## Try it

You need only Docker. From a clone of this repository:

```
docker compose -f docker-compose.demo.yml up --build
```

The first build downloads the libraries and takes a few minutes. When the log says `The demo is ready`, open
<http://localhost:8001/swagger-ui.html>.

1. Open `POST /users/login`, press *Try it out* and send `{"username": "admin", "password": "photon-demo"}`.
2. Copy the `jwt` from the answer, press *Authorize* at the top and paste it.

| User | May |
|---|---|
| `admin` | everything |
| `agent` | customers, orders, subscriptions; read invoices |
| `finance` | payments, receivables, journals, reports |
| `auditor` | only read reports and invoices |

All four have the password `photon-demo`. The demo is only reachable from your own computer, and its mails never
leave it. If port 8001 or 8025 is taken, set `PHOTON_PORT` or `PHOTON_MAIL_PORT` to another one. This stops the demo and removes
all its data:

```
docker compose -f docker-compose.demo.yml down -v
```

### Six things to look at

The demo has two customers and their last two full months, counted back from today. `companyCode` is always `PHOTON_MH`, and dates
look like `2026-12-28`.

1. **The invoices in the customers' inbox:** open <http://localhost:8025>. Each mail has the PDF.
2. **An invoice and its journal:** take a number from `GET /invoices`, and send it to `GET /dev/billing/invoices/{invoiceNumber}`
3. **Who owes what, by age:** `GET /receivables` with today as `asOf`
4. **The balance sheet:** `GET /reports/balance-sheet` with today as `asOf`
5. **Your own call:** send this to `POST /dev/usage/events`, with today's date. It goes through Kafka.

   ```json
   {"schemaVersion": 1, "eventId": "MY-CALL-1", "sourceSystem": "DEMO-SWITCH", "companyCode": "PHOTON_MH",
    "subscriberId": "SUB-ASHA", "usageType": "VOICE", "quantity": 120, "unit": "SECONDS",
    "occurredAt": "2026-12-28T00:00:00Z"}
   ```

   `GET /dev/usage/status` (`sourceSystem` DEMO-SWITCH, `eventId` MY-CALL-1) shows the charge of 1.20 and its journal. Send it
   again: it is still charged once.
6. **Whether it all adds up:** `POST /dev/reconciliation/runs` with today as `asOf`. The answer is `BALANCED`, and your call is
   counted.

## Follow one customer

Asha Rao orders a plan with a monthly fee of 499.00 and a one-off fee of 100.00. The first month:

| | Amount | Booked as |
|---|---:|---|
| 1,000 seconds of calls at 0.01, 2,048 MB at 0.05, 10 SMS at 0.25 | 114.90 | on each day of use: Unbilled Receivables to Usage Revenue |
| One-off fee and monthly fee | 599.00 | by the days of service: Unbilled Receivables to fee revenue |
| **Invoice** before tax | 713.90 | Unbilled Receivables to Accounts Receivable |
| CGST 9% and SGST 9%, same state as the company | 128.50 | Accounts Receivable to CGST and SGST Output, 64.25 each |
| **Invoice** total | **842.40** | |
| Payment by UPI | 842.40 | Bank to Accounts Receivable |

The network sent one of the calls twice; it is in the 1,000 seconds once. The second customer, in another state, pays IGST. It paid
only a part of its first invoice, so the rest is overdue.

## Decisions

Each one is a page with the reason and the price of it.

- [A repeated request never books twice](docs/adr/0001-idempotent-posting.md)
- [Usage is saved and priced before it is posted](docs/adr/0002-usage-intake.md)
- [Usage is revenue on the day of use, not on the day of the invoice](docs/adr/0003-revenue-at-usage.md)
- [Nothing posted is ever changed](docs/adr/0004-corrections.md)
- [Prices have a start date and are never edited](docs/adr/0005-dated-prices.md)
- [A payment belongs to the account, and its use is worked out](docs/adr/0006-payments.md)
- [Fees are revenue over the days of service](docs/adr/0007-fee-revenue.md)
- [A separate check compares the books with their sources](docs/adr/0008-reconciliation.md)
- [A load test counts only when every charge is right](docs/adr/0009-load-test.md)
- [Every change to the database is a numbered file](docs/adr/0010-database-versions.md)
- [An invoice is finished when it is issued, and its mail comes later](docs/adr/0011-documents-and-mail.md)

## Tests

`./mvnw test` runs about 530 tests. It needs Java 17 and Docker: the tests with a database run against a real PostgreSQL in a
container, and some also with an embedded Kafka broker. They include two requests at the same moment, a crash between two steps, and the demo
started on 31 January, 1 March and 29 February. GitHub runs all of them on every push, and starts the demo as described above.

## Load test

1,000 customers and 100,000 usage records of one month, 5% of them sent twice, then the bill run and the reconciliation:

```
docker compose -f docker-compose.load.yml up --build --detach
docker compose -f docker-compose.load.yml logs --follow load
```

The second command ends with the times and `Result: OK`. That line appears only if every record is charged once at the right price,
nothing was rejected, every customer has one invoice and the reconciliation is `BALANCED`.

Measured on AMD Ryzen 5 4600H, 6 cores, 16 GB, Windows with Docker Desktop, on 1 January 2027:

| | Time | |
|---|---:|---|
| 100,000 usage records, and 5,000 of them again | 209.5 s | 477 records per second |
| Bill run | 29.2 s | 1,000 invoices |
| Reconciliation | 5.2 s | `BALANCED` |
| The same with the application killed and started again in the middle | 257.4 s | every record still charged once |

To see what a crash does, stop the application while records are being booked, and start it again. The result must still be OK:

```
docker compose -f docker-compose.load.yml kill app
docker compose -f docker-compose.load.yml start app
```

Remove it with `docker compose -f docker-compose.load.yml down -v`, also before another run. Sender, database, Kafka and application
share one computer here. Many users of the API at the same time were not measured.

## What it does not do

- No screens.
- The PDFs know Latin letters only. A credit note leaves room for a signature, which GST asks for; nothing signs it yet.
- Nobody learns when a mail bounces after the mail server took it.
- Postpaid only, one currency per account, bills at the end of the month of service.
- No GST returns or e-invoicing, no TDS, no GST on advance payments. An accountant has not reviewed the tax and revenue rules.

## How it was built

The design decisions are mine; each part was discussed and written down before it was coded. Much of the code was
written with an AI assistant (Claude), and most of those commits name it as co-author.

For development, `docker-compose.yml` starts only PostgreSQL and Kafka, and `docs/demo` has the SQL for a developer's database.
The tables come from the files in `src/main/resources/db/migration`, which the application applies when it starts. After a change
to an entity, add the next file; a test says what is missing. A file that is merged is never changed.
