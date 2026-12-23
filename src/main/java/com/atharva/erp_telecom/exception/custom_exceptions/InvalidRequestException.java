package com.atharva.erp_telecom.exception.custom_exceptions;

/** The request is readable and each field is valid, but together they do not make sense. Answered with 400. */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) {
        super(message);
    }
}
