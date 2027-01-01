# ADR 0011: An invoice is finished when it is issued, and its mail comes later

Status: Accepted

## Context

The amounts on the invoices were right, but the invoice as a document did not follow the GST rules (CGST rules 46 and 53). Its number
had 20 characters and could have gaps, the seller had no address and no GSTIN, and a customer who moved would have changed the address
on old invoices. Nobody received anything either. Mail servers are slow and sometimes down, and the bill run must not wait for them.

## Decision

1. Numbers like `MH-2627-000001` come from one counter row per company, financial year and kind of document. The row stays locked until
   the invoice is saved, so an invoice that fails gives its number back.
2. Names, addresses, GSTINs, service codes and the GST rate are copied onto the invoice when it is issued. A company without them
   cannot bill, and the result of the bill run says what is missing.
3. The transaction that posts an invoice also writes a row in `document_mail`. There is no mail for an invoice that is not in the
   ledger, and none gets lost.
4. A worker makes the PDF, keeps it in the database and sends it. From then on everyone gets the same file.
5. An attempt is counted before it starts. A failed one is repeated after 1, 5, 30 and 120 minutes, then the mail is `FAILED` and
   waits for a person.
6. The PDF comes from an HTML page with openhtmltopdf (LGPL). iText's free version is AGPL, which asks for the source of the whole
   application.
7. Mail is off by default. A developer's database may hold real addresses. Documents issued while it is off are not sent later.

## Consequences

- Two bill runs for one company wait for each other while one of them saves an invoice.
- A crash after the mail server took a mail sends it twice. Nobody can rule that out with mail. Both have the same Message-ID, so many
  mail programs show one. A missing invoice would be worse.
- Invoices from before this decision keep their number. Their PDF is made at the first download, with the details of that day.
- A PDF takes about 20 KB. 100,000 customers need 2 GB a month; at that size the files belong in a file store.
- Rule 53 asks for a signature on a credit note. The page leaves room for it, and a digital signature would be the next step.
- An accountant has not checked the printed pages.
