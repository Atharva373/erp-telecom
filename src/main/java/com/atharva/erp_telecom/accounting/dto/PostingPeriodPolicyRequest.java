package com.atharva.erp_telecom.accounting.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/**
 * Body of POST /masterdata/finance/accounting/posting-period-policy. It has no id on purpose: the old endpoint took
 * the entity, so a body carrying an existing id overwrote that policy instead of creating a new one.
 * A null number or flag keeps the entity's default.
 */
public record PostingPeriodPolicyRequest(
        @NotBlank String companyCode,
        @Min(0) Integer bufferBeforeEndMinutes,
        @Min(0) Integer bufferAfterStartMinutes,
        @Min(0) Integer softCloseAfterMinutes,
        @Min(0) Integer hardLockAfterDays,
        Boolean allowBackdatedPosting,
        Boolean allowFuturePosting,
        @NotNull LocalDate effectiveFrom,
        LocalDate effectiveTo
) {

    @AssertTrue(message = "effectiveTo must not be before effectiveFrom")
    public boolean isEffectiveRangeValid() {
        return effectiveFrom == null || effectiveTo == null || !effectiveTo.isBefore(effectiveFrom);
    }
}
