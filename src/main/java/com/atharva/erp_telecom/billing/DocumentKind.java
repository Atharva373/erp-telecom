package com.atharva.erp_telecom.billing;

/** A document for a customer that GST law gives a number series of its own. */
public enum DocumentKind {
    INVOICE(""),
    CREDIT_NOTE("C");

    private final String letter;

    DocumentKind(String letter) {
        this.letter = letter;
    }

    /** What follows the company's prefix in the number: MH-2627-000001 and MHC-2627-000001. */
    String letter() {
        return letter;
    }
}
