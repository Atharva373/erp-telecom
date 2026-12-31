# ADR 0006: A payment belongs to the account, and its use is worked out

Status: Accepted

## Context

Customers pay too much, too little, or one amount for several invoices. A paid flag on the invoice cannot say this, and a
stored open amount can differ from the payments behind it.

## Decision

1. A payment belongs to a billing account. One routine uses the money for the open invoices, the oldest due date first. It runs
   after every payment, invoice, credit note and reversal, and running it again changes nothing.
2. The use of money is a list of rows that are only added. Money set free again is a negative row.
3. What an invoice still needs is calculated when asked: total minus credit notes minus money used.
4. Only the payment itself makes a journal (debit 1010 Bank, credit 1100 Accounts Receivable), not its use.

## Consequences

- Money that nobody needs yet stays in 1100 and is used by the next invoice. The balance sheet shows it as a liability.
- Unused money is limited to INR 1,000 per account, because GST on advances is not built. An accountant should confirm this.
