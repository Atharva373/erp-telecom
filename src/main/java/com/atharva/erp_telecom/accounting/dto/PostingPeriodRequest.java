package com.atharva.erp_telecom.accounting.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/** Body of POST /config/finance/accounting/posting-periods. Period 13 is for adjustments after the year has ended. */
public record PostingPeriodRequest(
        @NotBlank String companyCode,
        @NotNull @Min(2000) @Max(2100) Integer fiscalYear,
        @NotNull @Min(1) @Max(13) Integer postingPeriod,
        @NotNull LocalDateTime periodStart,
        @NotNull LocalDateTime periodEnd
) {

    @AssertTrue(message = "periodEnd must be after periodStart")
    public boolean isRangeValid() {
        return periodStart == null || periodEnd == null || periodEnd.isAfter(periodStart);
    }
}
