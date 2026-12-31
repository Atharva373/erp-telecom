package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.billing.RevenueRunService.RevenueRunResult;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class RevenueController {

    private final RevenueRunService revenueRun;
    private final EarnedFeeRepository earnedFees;
    private final SubscriptionService subscriptions;

    /** One booked part; a correction is one more row with the same first day, and its amount can be negative. */
    public record EarnedFee(FeeType feeType, LocalDate firstDay, LocalDate lastDay, BigDecimal amount,
                            LocalDateTime postingDate, Long journalId) {
        static EarnedFee of(EarnedFeeEntity e) {
            return new EarnedFee(e.getFeeType(), e.getFirstDay(), e.getLastDay(), e.getAmount(), e.getPostingDate(),
                    e.getJournalEntryId());
        }
    }

    public record EarnedFees(Long subscriptionId, String subscriptionNumber, BigDecimal total, List<EarnedFee> parts) {
    }

    /** Books what is earned up to a month end and not booked yet, e.g. POST /revenue/runs?upTo=2027-01-31 */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/revenue/runs")
    public RevenueRunResult run(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate upTo) {
        return revenueRun.run(upTo);
    }

    /** What a subscription has earned in fees, in the order it was booked, with the journal of every part. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE','AUDITOR')")
    @GetMapping("/subscriptions/{id}/earned-fees")
    public EarnedFees earnedFees(@PathVariable Long id) {
        String number = subscriptions.get(id).getContractNumber();
        List<EarnedFee> parts = earnedFees.findByContractIdOrderById(id).stream().map(EarnedFee::of).toList();
        return new EarnedFees(id, number, parts.stream().map(EarnedFee::amount).reduce(BigDecimal.ZERO, BigDecimal::add), parts);
    }
}
