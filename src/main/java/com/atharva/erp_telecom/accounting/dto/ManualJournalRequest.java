package com.atharva.erp_telecom.accounting.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A journal that a person enters, such as rent or capital.
 *
 * @param voucherNumber identifies the journal in the company, so that sending it twice books it once
 * @param date          the day it is booked on, not in the future
 */
public record ManualJournalRequest(@NotBlank String companyCode, @NotBlank @Size(max = 50) String voucherNumber,
                                   @NotNull LocalDate date, @NotBlank @Size(max = 500) String reason,
                                   @NotNull @Size(min = 2, max = 100) List<@NotNull @Valid Line> lines) {

    /** Either a debit or a credit. */
    public record Line(@NotBlank String accountCode, @Positive @Digits(integer = 13, fraction = 2) BigDecimal debit,
                       @Positive @Digits(integer = 13, fraction = 2) BigDecimal credit) {
    }
}
