package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record PaymentResponse(String paymentNumber, Long billingAccountId, BigDecimal amount, String currencyCode,
                              PaymentMethod method, String reference, LocalDate receivedOn, String note,
                              Long journalId, LocalDateTime postingDate, LocalDateTime createdOn, String createdBy) {

    static PaymentResponse of(PaymentEntity p) {
        return new PaymentResponse(p.getPaymentNumber(), p.getFinanceProfileId(), p.getAmount(), p.getCurrencyCode(),
                p.getMethod(), p.getReference(), p.getReceivedOn(), p.getNote(), p.getJournalEntryId(),
                p.getPostingDate(), p.getCreatedOn(), p.getCreatedBy());
    }
}
