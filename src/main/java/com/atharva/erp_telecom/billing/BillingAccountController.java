package com.atharva.erp_telecom.billing;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Billing accounts cannot be deleted: usage, invoices and journals refer to them. */
@PreAuthorize("hasAnyRole('ADMIN','AGENT')")
@RestController
@RequiredArgsConstructor
public class BillingAccountController {

    private final BillingAccountService service;

    @PostMapping("/customers/{customerId}/billing-accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public BillingAccountResponse create(@PathVariable Long customerId, @Valid @RequestBody BillingAccountRequest request) {
        return BillingAccountResponse.of(service.create(customerId, request));
    }

    @GetMapping("/customers/{customerId}/billing-accounts")
    public List<BillingAccountResponse> ofCustomer(@PathVariable Long customerId) {
        return service.ofCustomer(customerId).stream().map(BillingAccountResponse::of).toList();
    }

    @GetMapping("/billing-accounts/{id}")
    public BillingAccountResponse get(@PathVariable Long id) {
        return BillingAccountResponse.of(service.get(id));
    }

    @PatchMapping("/billing-accounts/{id}")
    public BillingAccountResponse update(@PathVariable Long id, @Valid @RequestBody BillingAccountUpdateRequest request) {
        return BillingAccountResponse.of(service.update(id, request));
    }
}
