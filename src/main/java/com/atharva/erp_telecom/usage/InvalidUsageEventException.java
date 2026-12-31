package com.atharva.erp_telecom.usage;

/**
 * The event can never succeed, however often it is retried: bad JSON, unknown schema
 * version, unknown subscriber, missing rate. The Kafka error handler sends these
 * straight to the dead-letter topic without retrying.
 */
public class InvalidUsageEventException extends RuntimeException {
    public InvalidUsageEventException(String message) {
        super(message);
    }

    public InvalidUsageEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
