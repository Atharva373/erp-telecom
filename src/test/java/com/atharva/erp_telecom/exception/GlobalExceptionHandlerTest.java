package com.atharva.erp_telecom.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Unexpected errors reach the client without internals; security and Spring MVC errors keep their status. */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/orders/checkout");

    @Test
    void unexpectedErrorHidesMessageAndStackTrace() {
        ResponseEntity<Object> response = handler.handleGeneral(
                new IllegalStateException("relation \"orders\" does not exist"), request);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        String message = String.valueOf(((Map<?, ?>) response.getBody()).get("message"));
        assertThat(message).doesNotContain("orders").doesNotContain("IllegalStateException").doesNotContain("at ");
    }

    @Test
    void accessDeniedIs403() {
        assertThat(handler.handleGeneral(new AccessDeniedException("Access Denied"), request)
                .getStatusCode().value()).isEqualTo(403);
    }

    @Test
    void unreadableBodyIs400() {
        HttpMessageNotReadableException bad = new HttpMessageNotReadableException(
                "JSON parse error", new MockHttpInputMessage(new byte[0]));
        assertThat(handler.handleGeneral(bad, request).getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void springClientErrorsKeepTheirStatus() {
        ResponseEntity<Object> response = handler.handleGeneral(
                new HttpRequestMethodNotSupportedException(HttpMethod.PUT.name()), request);

        assertThat(response.getStatusCode().value()).isEqualTo(405);
    }
}
