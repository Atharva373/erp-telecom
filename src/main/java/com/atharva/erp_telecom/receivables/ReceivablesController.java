package com.atharva.erp_telecom.receivables;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ReceivablesController {

    private final ReceivablesService service;

    /** For AGENT too: a customer asks them what is still to be paid. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE','AGENT')")
    @GetMapping("/billing-accounts/{billingAccountId}/balance")
    public ReceivablesService.Balance balance(@PathVariable Long billingAccountId) {
        return service.balance(billingAccountId);
    }
}
