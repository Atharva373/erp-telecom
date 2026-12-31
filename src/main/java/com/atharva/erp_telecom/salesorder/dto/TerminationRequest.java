package com.atharva.erp_telecom.salesorder.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** @param endDate the last day of service, from the start date to today; usage on that day is still charged */
public record TerminationRequest(@NotNull LocalDate endDate, @NotBlank @Size(max = 255) String reason) {
}
