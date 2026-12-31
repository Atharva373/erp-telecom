package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.crm.dto.CustomerRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;
import java.util.List;

/** What the network knows about each line of the order. Every line is needed: an order starts as a whole. */
public record ActivationRequest(@NotEmpty List<@NotNull @Valid Line> lines) {

    /**
     * @param subscriberId the id that this connection's usage events carry
     * @param startDate    first day of service, from the order date to today; today when it is left out
     */
    public record Line(
            @NotNull Long orderLineId,
            @NotNull @Pattern(regexp = "\\S{1,64}", message = "must be 1 to 64 characters without spaces") String subscriberId,
            @Pattern(regexp = CustomerRequest.PHONE, message = CustomerRequest.PHONE_MESSAGE) String phone,
            LocalDate startDate) {
    }
}
