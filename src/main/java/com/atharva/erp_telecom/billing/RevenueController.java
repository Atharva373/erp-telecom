package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.RevenueRunService.RevenueRunResult;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class RevenueController {

    private final RevenueRunService revenueRun;

    /** Books what is earned up to a month end and not booked yet, e.g. POST /revenue/runs?upTo=2027-01-31 */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/revenue/runs")
    public RevenueRunResult run(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate upTo) {
        return revenueRun.run(upTo);
    }
}
