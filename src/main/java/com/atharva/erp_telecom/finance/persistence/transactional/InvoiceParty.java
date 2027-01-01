package com.atharva.erp_telecom.finance.persistence.transactional;

import jakarta.persistence.Embeddable;

/**
 * The seller or the customer as they were when the invoice was issued. Someone who moves later does not change it.
 *
 * @param address   one line of text per line of the address, or null when we do not know it
 * @param gstin     null for a consumer
 * @param stateCode the GST code of the state in the address
 */
@Embeddable
public record InvoiceParty(String name, String address, String gstin, String stateCode) {
}
