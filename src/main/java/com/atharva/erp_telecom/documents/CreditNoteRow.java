package com.atharva.erp_telecom.documents;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A credit note with everything it says. It is short enough to be the same in a list and on its own. */
public record CreditNoteRow(String creditNoteNumber, LocalDate creditNoteDate, String invoiceNumber, Long billingAccountId,
                            Long customerId, String customerName, String companyCode, String currencyCode, BigDecimal amount,
                            BigDecimal cgstAmount, BigDecimal sgstAmount, BigDecimal igstAmount, BigDecimal totalAmount,
                            MailStatus mail) {
}
