package com.atharva.erp_telecom.documents;

import java.util.List;

/** Everything on a printed invoice, as text. */
public record InvoicePage(String number, String date, PrintedParty seller, PrintedParty customer, String period, String dueDate,
                          String billingAccount, String placeOfSupply, String currency, List<Line> lines, String taxableValue,
                          List<Tax> taxes, String total) {

    /** @param detail a second, smaller line, or null */
    public record Line(String description, String detail, String serviceCode, String quantity, String price, String amount) {
    }

    public record Tax(String name, String amount) {
    }
}
