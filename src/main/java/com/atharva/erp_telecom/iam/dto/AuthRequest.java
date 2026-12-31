package com.atharva.erp_telecom.iam.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;

public class AuthRequest {
    // Login and register both accept "username" and "userName", so a client using either spelling gets a real answer instead of a 401 that looks like a wrong password.
    @JsonAlias("userName")
    @NotBlank
    private String username;
    @NotBlank
    private String password;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
