package com.atharva.erp_telecom.utils;

import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;

/** Reads the body of the endpoints that take one object, or with bulk=true a list of them. */
public final class RequestBodies {

    private RequestBodies() {
    }

    public static <T> List<T> read(ObjectMapper mapper, Object body, boolean bulk, Class<T> type) {
        if (bulk != body instanceof List) {
            throw new InvalidRequestException(bulk ? "With bulk=true the body must be a list" : "For a list use bulk=true");
        }
        List<?> items = bulk ? (List<?>) body : List.of(body);
        try {
            return items.stream().map(item -> mapper.convertValue(item, type)).toList();
        } catch (IllegalArgumentException e) {
            // Jackson's message names classes, so it is not passed on.
            throw new InvalidRequestException("A field of the body has a value of the wrong type");
        }
    }
}
