package com.atharva.erp_telecom.finance.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * What a client may send to create a currency. Taking the entity itself as the request body would let a caller
 * set fields it must not control (active flag, audit timestamps).
 */
public record CurrencyRequest(
        @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter ISO 4217 code such as INR")
        String currencyCode,
        @NotBlank @Size(max = 50)
        String currencyName,
        @NotNull @Min(0) @Max(4)
        Integer decimalPlaces,
        @Size(max = 5)
        String symbol
) {
}
