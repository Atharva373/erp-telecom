package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param reference  identifies the payment outside this system: the UPI or cheque number, or the number of the
 *                   receipt for cash
 * @param receivedOn the day the money arrived; today when left out
 */
public record PaymentRequest(
        @NotNull @Positive @Digits(integer = 12, fraction = 2) BigDecimal amount,
        @NotNull PaymentMethod method,
        @NotBlank @Size(max = 100) String reference,
        LocalDate receivedOn,
        @Size(max = 500) String note) {
}
