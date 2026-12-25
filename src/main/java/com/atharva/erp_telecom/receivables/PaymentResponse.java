package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record PaymentResponse(String paymentNumber, Long billingAccountId, BigDecimal amount, String currencyCode,
                              PaymentMethod method, String reference, LocalDate receivedOn, String note,
                              List<PaidInvoice> pays, BigDecimal unused,
                              Long journalId, LocalDateTime postingDate, LocalDateTime createdOn, String createdBy,
                              boolean reversed, LocalDateTime reversedOn, String reversalReason, String reversedBy) {

    public record PaidInvoice(String invoiceNumber, BigDecimal amount) {
    }

    static PaymentResponse of(PaymentEntity p, List<PaidInvoice> pays) {
        BigDecimal used = pays.stream().map(PaidInvoice::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new PaymentResponse(p.getPaymentNumber(), p.getFinanceProfileId(), p.getAmount(), p.getCurrencyCode(),
                p.getMethod(), p.getReference(), p.getReceivedOn(), p.getNote(), pays,
                p.usableAmount().subtract(used), p.getJournalEntryId(), p.getPostingDate(),
                p.getCreatedOn(), p.getCreatedBy(), p.isReversed(), p.getReversedOn(), p.getReversalReason(), p.getReversedBy());
    }
}
