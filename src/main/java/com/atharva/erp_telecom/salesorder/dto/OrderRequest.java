package com.atharva.erp_telecom.salesorder.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** One line is one connection, so three connections are three lines (KDD-80). */
public record OrderRequest(
        @NotNull Long customerId,
        @NotNull Long billingAccountId,
        @NotEmpty List<@NotNull @Valid Line> lines,
        @Size(max = 255) String remarks) {

    /** Without a chargePlanId the line gets the product's default plan. */
    public record Line(@NotNull Long productId, Long chargePlanId) {
    }
}
