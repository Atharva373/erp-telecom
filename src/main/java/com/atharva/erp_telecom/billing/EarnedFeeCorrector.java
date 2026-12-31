package com.atharva.erp_telecom.billing;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;

/**
 * Corrects the revenue of finished months when a subscription starts or ends on a day in one of them. It runs after
 * the activation or termination is saved and in its own transaction: the service of a customer must not depend on
 * the ledger. If it fails, the next revenue run or bill run books the same difference.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EarnedFeeCorrector {

    private final EarnedFeeService earnedFees;
    private final RevenueRunService revenueRun;
    private final PlatformTransactionManager transactions;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void correct(ServiceDatesChanged changed) {
        LocalDate upTo = revenueRun.lastMonthEnd();
        // The transaction of the caller is over but still attached to the thread, so a new one is needed.
        TransactionTemplate tx = new TransactionTemplate(transactions);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            tx.executeWithoutResult(s -> earnedFees.earn(changed.billingAccountId(), upTo));
        } catch (RuntimeException e) {
            log.warn("Could not correct the earned fees of billing account {} up to {}; the next revenue run will",
                    changed.billingAccountId(), upTo, e);
        }
    }
}
