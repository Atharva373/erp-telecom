package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Slice 3 step 5: the balance check and the life of a run. Each test puts back what it broke. */
class ReconciliationServiceIntegrationTest extends ReconciliationTestBase {

    private static final String OPEN_CONFLICT = """
            INSERT INTO usage_conflict (source_system, source_event_id, payload_hash, received_on, status)
            VALUES ('SW1', 'call-1', 'x', NOW(), 'OPEN')
            """;

    @Autowired ReconciliationService service;
    @Autowired ReconciliationRunRepository runs;
    @Autowired ReconciliationFindingRepository findings;
    @Autowired BalanceCheck balanceCheck;
    @Autowired TransactionTemplate tx;

    @AfterEach
    void repair() {
        jdbc.update("UPDATE journal_entry_lines SET amount = 6.00 WHERE amount = 7.00");
        jdbc.update("DELETE FROM usage_conflict");
    }

    private List<Finding> balance(LocalDate asOf) {
        return balanceCheck.run(ReconciliationScope.of(asOf, Instant.now(), ledgerZone));
    }

    /** One line of call-2's journal: the header, and so checks C1 to C8, still look right. */
    private void breakJournalLine() {
        assertThat(jdbc.update("UPDATE journal_entry_lines SET amount = 7.00 WHERE amount = 6.00 AND account_code = '1150'"))
                .isEqualTo(1);
    }

    @Test
    void cleanBooksAreBalancedAndEveryRunIsKept() {
        ReconciliationRunEntity first = service.run(YEAR_END);
        ReconciliationRunEntity second = service.run(YEAR_END);

        assertThat(second.getId()).isGreaterThan(first.getId());
        ReconciliationRunEntity saved = runs.findById(first.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(RunStatus.BALANCED);
        assertThat(saved.getUsageCount()).isEqualTo(4);
        assertThat(saved.getZeroRatedCount()).isEqualTo(1);
        assertThat(saved.getInvoiceCount()).isEqualTo(1);
        assertThat(saved.getFinishedAt()).isNotNull();
        assertThat(findings.findByRun_IdOrderById(first.getId())).isEmpty();
    }

    @Test
    void balanceHoldsOnDaysBeforeTheInvoiceToo() {
        assertThat(balance(LocalDate.parse("2026-12-09"))).isEmpty();   // nothing used yet
        assertThat(balance(LocalDate.parse("2026-12-20"))).isEmpty();   // used, invoice dated 31 December
        assertThat(balance(YEAR_END)).isEmpty();                        // only the late session is unbilled
    }

    @Test
    void c9FindsWhatTheRecordChecksCannotSee() {
        breakJournalLine();
        ReconciliationRunEntity run = service.run(YEAR_END);

        assertThat(run.getStatus()).isEqualTo(RunStatus.DIFFERENCES);
        assertThat(run.getErrorCount()).isEqualTo(2);
        assertThat(run.getErrorAmount()).isEqualByComparingTo("2.00");
        List<ReconciliationFindingEntity> found = findings.findByRun_IdOrderById(run.getId());
        // C15 names the journal, C9 the balance that it made wrong
        assertThat(found).extracting(ReconciliationFindingEntity::getCheckCode)
                .containsExactly(CheckCode.C9_UNBILLED_BALANCE, CheckCode.C15_LEDGER);
        assertThat(found.get(0)).satisfies(f -> {
            assertThat(f.getRecordRef()).isEqualTo("account:11");
            assertThat(f.getExpectedAmount()).isEqualByComparingTo("0.01");
            assertThat(f.getActualAmount()).isEqualByComparingTo("1.01");
        });
    }

    @Test
    void aWarningAloneLeavesTheBooksBalanced() {
        jdbc.update(OPEN_CONFLICT);
        ReconciliationRunEntity run = service.run(YEAR_END);
        assertThat(run.getStatus()).isEqualTo(RunStatus.BALANCED);
        assertThat(run.getWarningCount()).isEqualTo(1);
    }

    @Test
    void aCheckThatCannotRunMakesTheRunFailedAndSavesNoFindings() {
        breakJournalLine();
        jdbc.execute("ALTER TABLE rejected_usage RENAME TO rejected_usage_gone");
        ReconciliationRunEntity run;
        try {
            run = service.run(YEAR_END);
        } finally {
            jdbc.execute("ALTER TABLE rejected_usage_gone RENAME TO rejected_usage");
        }
        assertThat(runs.findById(run.getId()).orElseThrow().getStatus()).isEqualTo(RunStatus.FAILED);
        assertThat(run.getFailureReason()).contains("rejected_usage");
        assertThat(findings.findByRun_IdOrderById(run.getId())).isEmpty();
    }

    @Test
    void allChecksSeeTheSameMoment() throws Exception {
        // Hold the run at C1, after it has read its counts, and commit a change that C3 would report.
        CompletableFuture<ReconciliationRunEntity> running = tx.execute(s -> {
            jdbc.execute("LOCK TABLE rejected_usage IN ACCESS EXCLUSIVE MODE");
            CompletableFuture<ReconciliationRunEntity> run = CompletableFuture.supplyAsync(() -> service.run(YEAR_END));
            await().atMost(Duration.ofSeconds(20)).until(() -> jdbc.queryForObject(
                    "SELECT COUNT(*) FROM pg_locks WHERE NOT granted AND relation = 'rejected_usage'::regclass",
                    Integer.class) == 1);
            jdbc.update(OPEN_CONFLICT);
            return run;
        });
        assertThat(running.get(20, TimeUnit.SECONDS).getWarningCount()).isZero();
        assertThat(service.run(YEAR_END).getWarningCount()).isEqualTo(1);
    }
}
