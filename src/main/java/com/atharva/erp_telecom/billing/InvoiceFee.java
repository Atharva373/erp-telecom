package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;

/** A fee and the subscription it is for. */
record InvoiceFee(Contract subscription, Fee fee) {

    /** What the customer reads on the invoice line. */
    String description() {
        String name = subscription.getProduct().getProductName() + ", " + subscription.getSubscriberId();
        return fee.type() == FeeType.ONE_OFF ? "One-off fee, " + name
                : "Monthly fee, " + name + ", " + fee.firstDay() + " to " + fee.lastDay();
    }
}
