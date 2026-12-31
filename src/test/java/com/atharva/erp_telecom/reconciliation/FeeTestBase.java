package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillRunResult;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageOutcome;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Subscriptions with fees for the slice 7 tests. Every test uses its own billing account in Karnataka (IGST) with
 * its own bill day, so that no two tests are billed by the same run.
 */
abstract class FeeTestBase extends ReconciliationTestBase {

    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;
    @Autowired FeeChecks feeChecks;
    @Autowired PaymentChecks paymentChecks;
    @Autowired LedgerChecks ledgerChecks;
    @Autowired PlatformTransactionManager transactions;

    @BeforeAll
    void openPeriods() {
        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW()),
                       (3, 1, 2027, 2, 'OPEN', '2027-02-01 00:00:00', '2027-02-28 23:59:59', NOW())""");
    }

    /** For subscriptions that start in 2026 before December, because fees are booked in the month of the service. */
    void openPeriodsFromMarch() {
        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                SELECT m + 1, 1, 2026, m, 'OPEN', make_timestamp(2026, m, 1, 0, 0, 0),
                       make_timestamp(2026, m, 1, 23, 59, 59) + INTERVAL '1 month' - INTERVAL '1 day', NOW()
                FROM generate_series(3, 11) m""");
    }

    /**
     * Subscription, plan and billing account with the same id, in service from a day on. The subscriber id is S-id.
     */
    void subscription(long id, int billDay, String start, String monthlyFee, String oneOffFee) {
        jdbc.update("""
                INSERT INTO finance_profile (finance_profile_id, business_entity_id, profile_type, profile_code, control_account_id,
                                             currency_code, payment_term_days, credit_check_required, active, company_code,
                                             bill_cycle_day, place_of_supply_state_code, created_on, modified_on)
                VALUES (?, 1, 'AR', 'AR-' || ?, 3, 'INR', 15, false, true, 'PHOTON_MH', ?, '29', NOW(), NOW())""", id, id, billDay);
        subscriptionOn(id, id, start, monthlyFee, oneOffFee);
    }

    /** One more subscription on a billing account that exists. */
    void subscriptionOn(long account, long id, String start, String monthlyFee, String oneOffFee) {
        jdbc.update("""
                INSERT INTO charge_plan (charge_plan_id, product_id, plan_type, is_default, billing_cycle, currency,
                                         recurring_charge, one_off_charge, created_on, updated_on)
                VALUES (?, 1, 'POSTPAID', false, 'MONTHLY', 'INR', ?::numeric, ?::numeric, NOW(), NOW())""", id, monthlyFee, oneOffFee);
        jdbc.update("INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on) "
                + "VALUES (?, 'VOICE', 0.10, '2000-01-01', 'Test', 'test', NOW())", id);
        jdbc.update("INSERT INTO order_items (order_item_id, order_line_item_number, order_id, product_id, quantity, price, created_on, updated_on) "
                + "VALUES (?, 'LINE-' || ?, 1, 1, 1, 0, NOW(), NOW())", id, id);
        jdbc.update("""
                INSERT INTO contracts (contract_id, contract_number, business_entity_id, product_id, contract_start_date, contract_status,
                                       order_item_id, charge_plan_id, subscriber_id, finance_profile_id, created_on, updated_on)
                VALUES (?, 'C-' || ?, 1, 1, ?::date, 'ACTIVE', ?, ?, 'S-' || ?, ?, ?::timestamp, NOW())""",
                id, id, start, id, id, id, account, start);
    }

    void call(long subscription, String eventId, String seconds, String day) {
        assertThat(pipeline.handle(new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "S-" + subscription, UsageType.VOICE,
                new BigDecimal(seconds), UsageUnit.SECONDS, Instant.parse(day + "T10:00:00Z")))).isEqualTo(UsageOutcome.POSTED);
    }

    /** Bills and returns the number of the one new invoice. */
    String bill(String runDate) {
        BillRunResult result = billRun.run(LocalDate.parse(runDate));
        assertThat(result.failed()).isZero();
        assertThat(result.invoicesCreated()).isEqualTo(1);
        return result.invoiceNumbers().get(0);
    }

    /** Every line as "what first..last amount", in the order of the invoice. */
    List<String> lines(String invoice) {
        return jdbc.queryForList("""
                SELECT COALESCE(l.fee_type || ' ' || l.first_day || '..' || l.last_day, l.usage_type) || ' ' || ROUND(l.base_amount, 2)
                FROM invoice_items l JOIN invoice i USING (invoice_id)
                WHERE i.invoice_number = ? ORDER BY l.invoice_item_id""", String.class, invoice);
    }

    List<String> journal(String invoice) {
        return jdbc.queryForList("""
                SELECT l.account_code || ' ' || l.entry_type || ' ' || l.amount
                FROM journal_entry_lines l JOIN invoice i ON i.journal_entry_id = l.journal_entry_id
                WHERE i.invoice_number = ? ORDER BY l.sort_order""", String.class, invoice);
    }

    /** What a subscription has earned, in the order it was booked: "what first..last amount on posting day". */
    List<String> earned(long subscription) {
        return jdbc.queryForList("""
                SELECT fee_type || ' ' || first_day || '..' || last_day || ' ' || amount || ' on ' || CAST(posting_date AS date)
                FROM earned_fee WHERE contract_id = ? ORDER BY id""", String.class, subscription);
    }

    List<String> findings(String asOf) {
        ReconciliationScope scope = ReconciliationScope.of(LocalDate.parse(asOf), Instant.now(), ledgerZone);
        List<Finding> all = new ArrayList<>(recordChecks.run(scope));
        all.addAll(balanceCheck.run(scope));
        all.addAll(feeChecks.run(scope));
        all.addAll(paymentChecks.run(scope));
        all.addAll(ledgerChecks.run(scope));
        return all.stream().map(f -> f.check().name().split("_")[0] + " " + f.recordRef() + " " + f.message()).toList();
    }

    /** Runs the first in a transaction that stays open until the second is seen waiting for it. Returns what the second gave. */
    Object whileOpen(Runnable first, Callable<Object> second) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Object> waiting = new TransactionTemplate(transactions).execute(tx -> {
                first.run();
                Future<Object> started = pool.submit(() -> {
                    try {
                        return second.call();
                    } catch (RuntimeException e) {
                        return e;
                    }
                });
                org.awaitility.Awaitility.await().until(() -> started.isDone() || jdbc.queryForObject(
                        "SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Long.class) > 0);
                assertThat(started.isDone()).as("the second must wait").isFalse();
                return started;
            });
            return waiting.get();
        } finally {
            pool.shutdown();
        }
    }
}
