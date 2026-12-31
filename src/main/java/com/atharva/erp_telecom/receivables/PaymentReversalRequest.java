package com.atharva.erp_telecom.receivables;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PaymentReversalRequest(@NotBlank @Size(max = 500) String reason) {
}
