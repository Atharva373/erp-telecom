package com.atharva.erp_telecom.reports;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** The financial reports of one company. A day that is left out is today. */
@PreAuthorize("hasAnyRole('ADMIN','FINANCE','AUDITOR')")
@RestController
@RequestMapping("/reports")
@RequiredArgsConstructor
public class ReportController {

    private final TrialBalanceService trialBalance;

    @GetMapping("/trial-balance")
    public TrialBalanceService.TrialBalance trialBalance(
            @RequestParam String companyCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return trialBalance.trialBalance(companyCode, asOf);
    }
}
