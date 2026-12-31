package com.atharva.erp_telecom.exception.custom_exceptions;

/** A repair was asked for on a record whose current state does not allow it, e.g. it was repaired already. */
public class RepairRefusedException extends RuntimeException {
    public RepairRefusedException(String message) {
        super(message);
    }
}
