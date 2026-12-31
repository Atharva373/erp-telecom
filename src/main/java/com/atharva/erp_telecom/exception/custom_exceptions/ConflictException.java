package com.atharva.erp_telecom.exception.custom_exceptions;

/** The request is valid, but not possible with the data as it is now. Answered with 409. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
