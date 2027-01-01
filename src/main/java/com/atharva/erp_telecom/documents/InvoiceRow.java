package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.invoicing.enums.InvoiceStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An invoice in a list.
 *
 * @param open what is still to be paid: the total minus credit notes and payments
 * @param mail null for an invoice from before there was any mail
 */
public record InvoiceRow(String invoiceNumber, LocalDate invoiceDate, LocalDate dueDate, Long billingAccountId, Long customerId,
                         String customerName, String companyCode, String currencyCode, BigDecimal totalAmount, BigDecimal credited,
                         BigDecimal paid, BigDecimal open, InvoiceStatus status, MailStatus mail) {
}
