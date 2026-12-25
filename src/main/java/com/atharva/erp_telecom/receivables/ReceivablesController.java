package com.atharva.erp_telecom.receivables;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class ReceivablesController {

    private final ReceivablesService service;
    private final AgeingService ageing;

    /** For AGENT too: a customer asks them what is still to be paid. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE','AGENT')")
    @GetMapping("/billing-accounts/{billingAccountId}/balance")
    public ReceivablesService.Balance balance(@PathVariable Long billingAccountId) {
        return service.balance(billingAccountId);
    }

    /** Everyone who owes money, split by how late it is. asOf is today when it is left out. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @GetMapping("/receivables")
    public AgeingService.Ageing receivables(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return ageing.ageing(asOf);
    }
}
