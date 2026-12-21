package com.atharva.erp_telecom.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unexpected errors reach the client without internals; security and Spring MVC errors keep their status. */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/orders/checkout");

    @Test
    void unexpectedErrorHidesMessageAndStackTrace() throws Exception {
        ResponseEntity<Object> response = handler.handleGeneral(
                new IllegalStateException("relation \"orders\" does not exist"), request);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        String message = String.valueOf(((Map<?, ?>) response.getBody()).get("message"));
        assertThat(message).doesNotContain("orders").doesNotContain("IllegalStateException").doesNotContain("at ");
    }

    @Test
    void accessDeniedIsLeftToSpringSecurity() {
        AccessDeniedException denied = new AccessDeniedException("Access Denied");
        assertThatThrownBy(() -> handler.handleGeneral(denied, request)).isSameAs(denied);
    }

    @Test
    void springClientErrorsKeepTheirStatus() throws Exception {
        ResponseEntity<Object> response = handler.handleGeneral(
                new HttpRequestMethodNotSupportedException(HttpMethod.PUT.name()), request);

        assertThat(response.getStatusCode().value()).isEqualTo(405);
    }
}
