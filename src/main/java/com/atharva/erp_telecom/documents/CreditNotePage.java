package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.documents.InvoicePage.Line;
import com.atharva.erp_telecom.documents.InvoicePage.Tax;

import java.util.List;

/** Everything on a printed credit note, as text. */
public record CreditNotePage(String number, String date, PrintedParty seller, PrintedParty customer, String invoiceNumber,
                             String invoiceDate, String billingAccount, String placeOfSupply, String currency, Line line,
                             String taxableValue, List<Tax> taxes, String total) {
}
