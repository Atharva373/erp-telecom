package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;

/** Something has to be filled in before this account can be billed. The message says what. */
class BillingRefusedException extends ConflictException {
    BillingRefusedException(String message) {
        super(message);
    }
}
