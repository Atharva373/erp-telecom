package com.atharva.erp_telecom.documents;

import com.atharva.erp_telecom.finance.persistence.transactional.InvoiceParty;

import java.util.ArrayList;
import java.util.List;

/** A name and the lines below it. */
public record PrintedParty(String name, List<String> lines) {

    static PrintedParty of(InvoiceParty party) {
        List<String> lines = new ArrayList<>();
        if (party.address() != null) {
            lines.addAll(party.address().lines().toList());
        }
        if (party.stateCode() != null) {
            lines.add(Print.state(party.stateCode()));
        }
        if (party.gstin() != null) {
            lines.add("GSTIN " + party.gstin());
        }
        return new PrintedParty(party.name(), lines);
    }
}
