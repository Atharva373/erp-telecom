package com.atharva.erp_telecom.reports;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
    private final AccountLedgerService accountLedger;
    private final ProfitAndLossService profitAndLoss;
    private final BalanceSheetService balanceSheet;

    @GetMapping("/trial-balance")
    public TrialBalanceService.TrialBalance trialBalance(
            @RequestParam String companyCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return trialBalance.trialBalance(companyCode, asOf);
    }

    /** Without from it starts with the financial year. */
    @GetMapping("/profit-and-loss")
    public ProfitAndLossService.ProfitAndLoss profitAndLoss(
            @RequestParam String companyCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return profitAndLoss.profitAndLoss(companyCode, from, to);
    }

    @GetMapping("/balance-sheet")
    public BalanceSheetService.BalanceSheet balanceSheet(
            @RequestParam String companyCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return balanceSheet.balanceSheet(companyCode, asOf);
    }

    /** The lines behind one balance. Without from it starts with the financial year. */
    @GetMapping("/accounts/{accountCode}")
    public AccountLedgerService.AccountLedger accountLedger(
            @PathVariable String accountCode, @RequestParam String companyCode,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        return accountLedger.ledger(companyCode, accountCode, from, to, page, size);
    }
}
