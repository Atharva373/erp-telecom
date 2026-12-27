package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Books the fees that were earned by the end of a month, for all billing accounts, so that the profit of the month
 * is complete before the invoices are there. Safe to run twice or late: it only books what is missing, also for
 * earlier months. Every billing account has its own transaction, so one failure never stops the run.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RevenueRunService {

    private final BillingAccountRepository billingAccounts;
    private final EarnedFeeService earnedFees;
    private final TransactionTemplate tx;
    private final Clock ledgerClock;

    /**
     * What one run did.
     *
     * @param accounts       billing accounts with a subscription that started by then
     * @param journals       journals that this run made; 0 when everything was booked already
     * @param failedAccounts billing accounts that hit an error. The log says why, and the next run tries again
     */
    public record RevenueRunResult(LocalDate upTo, int accounts, int journals, List<Long> failedAccounts) {
    }

    /** @param upTo the last day of a month that is over, or null for the last one */
    public RevenueRunResult run(LocalDate upTo) {
        LocalDate lastMonthEnd = lastMonthEnd();
        LocalDate day = upTo == null ? lastMonthEnd : upTo;
        if (!day.equals(YearMonth.from(day).atEndOfMonth()) || day.isAfter(lastMonthEnd)) {
            throw new InvalidRequestException("upTo " + day + " must be the last day of a month that is over; the latest is "
                    + lastMonthEnd);
        }
        List<Long> accounts = billingAccounts.findIdsWithSubscriptions(day);
        List<Long> failed = new ArrayList<>();
        int journals = 0;
        for (Long account : accounts) {
            try {
                journals += tx.execute(s -> earnedFees.earn(account, day));
            } catch (RuntimeException e) {
                failed.add(account);
                log.warn("Could not book the earned fees of billing account {} up to {}; the next run will", account, day, e);
            }
        }
        RevenueRunResult result = new RevenueRunResult(day, accounts.size(), journals, failed);
        log.info("Revenue run finished: {}", result);
        return result;
    }

    /** The end of the last month that is over, in the ledger time zone. */
    LocalDate lastMonthEnd() {
        return LocalDate.now(ledgerClock).withDayOfMonth(1).minusDays(1);
    }
}
