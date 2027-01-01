package com.atharva.erp_telecom.billing;

import java.time.LocalDate;
import java.util.List;

/**
 * What one bill run did.
 *
 * @param accountsDue     billing accounts whose cycle closes on the run date
 * @param invoicesCreated new invoices issued by this run
 * @param resumed         ISSUED invoices left by an earlier run that this run posted
 * @param skipped         accounts with nothing to bill, or already billed for this cycle
 * @param failed          accounts or invoices that hit an error; the rest of the run carried on
 * @param invoiceNumbers  invoices created or resumed by this run
 * @param problems        what has to be filled in before the accounts that were refused can be billed
 */
public record BillRunResult(
        LocalDate runDate,
        int accountsDue,
        int invoicesCreated,
        int resumed,
        int skipped,
        int failed,
        List<String> invoiceNumbers,
        List<String> problems
) {
}
