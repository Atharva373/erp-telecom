package com.atharva.erp_telecom.receivables;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** Not for AGENT: whoever sells does not also book the money. Payments cannot be changed or deleted. */
@PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
@RestController
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService service;
    private final PaymentAllocationRepository allocations;

    /** 201 for a new payment, 200 with the first one when it was sent before. */
    @PostMapping("/billing-accounts/{billingAccountId}/payments")
    public ResponseEntity<PaymentResponse> record(@PathVariable Long billingAccountId,
                                                  @Valid @RequestBody PaymentRequest request, Principal user) {
        PaymentService.Recorded recorded = service.record(billingAccountId, request, user.getName());
        return ResponseEntity.status(recorded.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(view(recorded.payment()));
    }

    @GetMapping("/payments/{paymentNumber}")
    public PaymentResponse get(@PathVariable String paymentNumber) {
        return view(service.get(paymentNumber));
    }

    /** For a returned cheque or a typing mistake. The payment stays visible, marked as reversed. */
    @PostMapping("/payments/{paymentNumber}/reverse")
    public PaymentResponse reverse(@PathVariable String paymentNumber, @Valid @RequestBody PaymentReversalRequest request,
                                   Principal user) {
        return view(service.reverse(paymentNumber, request.reason(), user.getName()));
    }

    private PaymentResponse view(PaymentEntity payment) {
        return PaymentResponse.of(payment, allocations.findPaidBy(payment.getId()));
    }
}
