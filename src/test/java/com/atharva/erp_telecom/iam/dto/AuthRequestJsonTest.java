package com.atharva.erp_telecom.iam.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Login used "username" and register used "userName"; both endpoints now accept either spelling. */
class AuthRequestJsonTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void loginAcceptsBothSpellings() throws Exception {
        assertThat(json.readValue("{\"username\":\"demo\",\"password\":\"p\"}", AuthRequest.class).getUsername()).isEqualTo("demo");
        assertThat(json.readValue("{\"userName\":\"demo\",\"password\":\"p\"}", AuthRequest.class).getUsername()).isEqualTo("demo");
    }

    @Test
    void registerAcceptsBothSpellings() throws Exception {
        assertThat(json.readValue("{\"userName\":\"demo\"}", RegisterRequest.class).getUserName()).isEqualTo("demo");
        assertThat(json.readValue("{\"username\":\"demo\"}", RegisterRequest.class).getUserName()).isEqualTo("demo");
    }
}
