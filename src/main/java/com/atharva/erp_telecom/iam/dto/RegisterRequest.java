package com.atharva.erp_telecom.iam.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.constraints.NotBlank;

// Note: there is deliberately no 'roles' field. Public registration cannot choose roles; ADMINs assign them separately.
public class RegisterRequest {
    @JsonAlias("username")
    @NotBlank
    private String userName;
    @NotBlank
    private String password;
    private String userFirstName;
    private String userLastName;

    public RegisterRequest() {}

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName) {
        this.userName = userName;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getUserFirstName() {
        return userFirstName;
    }

    public void setUserFirstName(String userFirstName) {
        this.userFirstName = userFirstName;
    }

    public String getUserLastName() {
        return userLastName;
    }

    public void setUserLastName(String userLastName) {
        this.userLastName = userLastName;
    }
}
