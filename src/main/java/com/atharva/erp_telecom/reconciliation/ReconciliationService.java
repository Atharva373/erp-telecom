package com.atharva.erp_telecom.reconciliation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One reconciliation run: reports what is missing or wrong and repairs nothing (KDD-37).
 *
 * <ol>
 *   <li>Save the run as RUNNING, so a run that dies stays visible.</li>
 *   <li>Run all checks in one read-only REPEATABLE READ transaction. They all see the same moment, so
 *       usage arriving meanwhile cannot make two checks disagree (KDD-41).</li>
 *   <li>Save the findings and the outcome together. If any check fails the run is FAILED, without
 *       findings: a check that did not run must never look like a clean result.</li>
 * </ol>
 */
@Slf4j
@Service
public class ReconciliationService {

    private static final String COUNTS = """
            SELECT (SELECT COUNT(DISTINCT (source_system, source_event_id)) FROM mediated_usage WHERE occurred_at < :usedBefore) AS usage_count,
                   (SELECT COUNT(*) FROM mediated_usage WHERE occurred_at < :usedBefore AND status = 'ZERO_RATED') AS zero_rated,
                   (SELECT COUNT(*) FROM invoice WHERE finance_profile_id IS NOT NULL AND cycle_end <= :asOf) AS invoice_count
            """;

    private final ReconciliationRunRepository runs;
    private final ReconciliationFindingRepository findings;
    private final RecordChecks recordChecks;
    private final BalanceCheck balanceCheck;
    private final FeeChecks feeChecks;
    private final PaymentChecks paymentChecks;
    private final LedgerChecks ledgerChecks;
    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId ledgerZone;
    private final TransactionTemplate tx;
    private final TransactionTemplate snapshot;

    public ReconciliationService(ReconciliationRunRepository runs, ReconciliationFindingRepository findings,
                                 RecordChecks recordChecks, BalanceCheck balanceCheck, FeeChecks feeChecks,
                                 PaymentChecks paymentChecks, LedgerChecks ledgerChecks,
                                 NamedParameterJdbcTemplate jdbc, ZoneId ledgerZone, PlatformTransactionManager transactions) {
        this.runs = runs;
        this.findings = findings;
        this.recordChecks = recordChecks;
        this.balanceCheck = balanceCheck;
        this.feeChecks = feeChecks;
        this.paymentChecks = paymentChecks;
        this.ledgerChecks = ledgerChecks;
        this.jdbc = jdbc;
        this.ledgerZone = ledgerZone;
        this.tx = new TransactionTemplate(transactions);
        this.snapshot = new TransactionTemplate(transactions);
        this.snapshot.setReadOnly(true);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /** What the snapshot transaction read. */
    private record Result(long usage, long zeroRated, long invoices, List<Finding> findings) {
    }

    /** Checks everything up to the end of asOf. Always a new run; earlier runs are kept as they are. */
    public ReconciliationRunEntity run(LocalDate asOf) {
        Instant startedAt = Instant.now();
        ReconciliationRunEntity started = new ReconciliationRunEntity();
        started.setAsOf(asOf);
        started.setStartedAt(startedAt);
        started.setStatus(RunStatus.RUNNING);
        Long runId = runs.save(started).getId();

        try {
            Result result = snapshot.execute(s -> check(ReconciliationScope.of(asOf, startedAt, ledgerZone)));
            ReconciliationRunEntity run = tx.execute(s -> save(runId, result));
            log.info("Reconciliation run {} as of {}: {}, {} error(s), {} warning(s)", runId, asOf,
                    run.getStatus(), run.getErrorCount(), run.getWarningCount());
            return run;
        } catch (RuntimeException e) {
            log.error("Reconciliation run {} as of {} failed", runId, asOf, e);
            return tx.execute(s -> fail(runId, e));
        }
    }

    private Result check(ReconciliationScope scope) {
        Map<String, Object> counts = jdbc.queryForMap(COUNTS, RecordChecks.parameters(scope));
        List<Finding> found = new ArrayList<>(recordChecks.run(scope));
        found.addAll(balanceCheck.run(scope));
        found.addAll(feeChecks.run(scope));
        found.addAll(paymentChecks.run(scope));
        found.addAll(ledgerChecks.run(scope));
        return new Result((Long) counts.get("usage_count"), (Long) counts.get("zero_rated"),
                (Long) counts.get("invoice_count"), found);
    }

    private ReconciliationRunEntity save(Long runId, Result result) {
        ReconciliationRunEntity run = runs.findById(runId).orElseThrow();
        BigDecimal errorAmount = BigDecimal.ZERO;
        for (Finding f : result.findings()) {
            ReconciliationFindingEntity e = new ReconciliationFindingEntity();
            e.setRun(run);
            e.setCheckCode(f.check());
            e.setSeverity(f.check().severity());
            e.setRecordRef(f.recordRef());
            e.setBillingAccountId(f.billingAccountId());
            e.setExpectedAmount(f.expected());
            e.setActualAmount(f.actual());
            e.setMessage(f.message());
            findings.save(e);
            if (e.getSeverity() == Severity.ERROR) {
                run.setErrorCount(run.getErrorCount() + 1);
                errorAmount = errorAmount.add(e.difference() == null ? BigDecimal.ZERO : e.difference().abs());
            } else {
                run.setWarningCount(run.getWarningCount() + 1);
            }
        }
        run.setErrorAmount(errorAmount);
        run.setUsageCount(result.usage());
        run.setZeroRatedCount(result.zeroRated());
        run.setInvoiceCount(result.invoices());
        run.setStatus(run.getErrorCount() == 0 ? RunStatus.BALANCED : RunStatus.DIFFERENCES);
        run.setFinishedAt(Instant.now());
        return run;
    }

    private ReconciliationRunEntity fail(Long runId, RuntimeException e) {
        ReconciliationRunEntity run = runs.findById(runId).orElseThrow();
        run.setStatus(RunStatus.FAILED);
        run.setFailureReason(e.toString());
        run.setFinishedAt(Instant.now());
        return run;
    }
}
