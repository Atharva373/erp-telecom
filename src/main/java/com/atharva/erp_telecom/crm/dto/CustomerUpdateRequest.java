package com.atharva.erp_telecom.crm.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A field that is left out keeps its value. The customer type is not here because it cannot change. */
public record CustomerUpdateRequest(
        @Size(max = 255) String firstName,
        @Size(max = 255) String lastName,
        @Size(max = 255) String legalName,
        @Email @Size(max = 255) String email,
        @Pattern(regexp = CustomerRequest.PHONE, message = CustomerRequest.PHONE_MESSAGE) String phone,
        @Size(max = 255) String addressLine1,
        @Size(max = 255) String addressLine2,
        String stateCode) {
}
