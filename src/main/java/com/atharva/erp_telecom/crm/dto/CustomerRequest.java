package com.atharva.erp_telecom.crm.dto;

import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * What a client may send to create a customer. Which names are required depends on the type, so
 * CustomerService checks that. There is no field for a government id, on purpose.
 */
public record CustomerRequest(
        @NotNull BusinessEntityType type,
        @Size(max = 255) String firstName,
        @Size(max = 255) String lastName,
        @Size(max = 255) String legalName,
        @Email @Size(max = 255) String email,
        @Pattern(regexp = PHONE, message = PHONE_MESSAGE) String phone,
        @Size(max = 255) String addressLine1,
        @Size(max = 255) String addressLine2,
        String stateCode) {

    public static final String PHONE = "[1-9][0-9]{9,14}";
    public static final String PHONE_MESSAGE = "must be 10 to 15 digits without +, spaces or a leading 0";
}
