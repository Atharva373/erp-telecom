package com.atharva.erp_telecom.accounting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JournalReversalRequest(@NotBlank @Size(max = 500) String reason) {
}
