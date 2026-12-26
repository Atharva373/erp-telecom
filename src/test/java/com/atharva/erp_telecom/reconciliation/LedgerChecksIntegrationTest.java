package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Slice 9 step 7: check C15. Each test breaks the ledger behind the back of the app and expects one finding. */
class LedgerChecksIntegrationTest extends ReportTestBase {

    @Autowired ReconciliationService reconciliation;

    private long journal;

    @BeforeAll
    void rent() {
        book("2027-01-15", "5100", "1010", "2000.00");
        journal = jdbc.queryForObject("SELECT MAX(id) FROM journal_entries", Long.class);
    }

    private List<String> c15(String asOf) {
        return ledgerChecks.run(ReconciliationScope.of(LocalDate.parse(asOf), Instant.now(), ledgerZone)).stream()
                .map(f -> f.recordRef() + " " + f.expected().setScale(2) + "/" + f.actual().setScale(2) + " " + f.message()).toList();
    }

    @Test
    void aGoodLedgerHasNoFindings() {
        assertThat(c15("2027-02-20")).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            UPDATE journal_entry_lines SET amount = 1999 WHERE account_code = '1010' AND | UPDATE journal_entry_lines SET amount = 2000 WHERE account_code = '1010' AND | 2000.00/1999.00 Debit and credit lines are not equal
            UPDATE journal_entry_lines SET amount = 1500 WHERE | UPDATE journal_entry_lines SET amount = 2000 WHERE | 2000.00/1500.00 Lines do not add up to the totals of the journal
            UPDATE journal_entry_lines SET account_code = '5999' WHERE account_code = '5100' AND | UPDATE journal_entry_lines SET account_code = '5100' WHERE account_code = '5999' AND | 2000.00/2000.00 Uses account 5999, which is not in the chart
            UPDATE journal_entry_lines SET account_category = 'ASSET' WHERE account_code = '5100' AND | UPDATE journal_entry_lines SET account_category = 'EXPENSE' WHERE account_code = '5100' AND | 2000.00/2000.00 Account 5100 has another category in the chart
            """)
    void aBrokenJournalIsFoundFromItsDayOn(String breakIt, String repairIt, String finding) {
        jdbc.update(breakIt + " journal_entry_id = ?", journal);
        try {
            assertThat(c15("2027-01-14")).isEmpty();
            assertThat(c15("2027-01-15")).containsExactly("journal:" + journal + " " + finding);
        } finally {
            jdbc.update(repairIt + " journal_entry_id = ?", journal);
        }
    }

    @Test
    void aJournalWithoutLinesIsFoundAndSaved() {
        jdbc.update("""
                INSERT INTO journal_entries (company_code, currency_code, event_type, fiscal_year, posting_period, posting_date,
                                             idempotency_key, ledger, total_debit, total_credit, balanced, posted, reversed, created_on)
                VALUES ('PHOTON_MH', 'INR', 'MANUAL_JOURNAL', 2027, 1, '2027-01-20', 'empty', 'PRIMARY', 5, 5, true, true, false, NOW())""");
        long empty = jdbc.queryForObject("SELECT id FROM journal_entries WHERE idempotency_key = 'empty'", Long.class);
        try {
            assertThat(c15("2027-02-20")).containsExactly("journal:" + empty + " 5.00/0.00 Has no lines");
            ReconciliationRunEntity run = reconciliation.run(LocalDate.parse("2027-02-20"));
            assertThat(run.getStatus()).isEqualTo(RunStatus.DIFFERENCES);
            assertThat(jdbc.queryForList("SELECT record_ref FROM reconciliation_finding WHERE run_id = ? AND check_code = 'C15_LEDGER'",
                    String.class, run.getId())).containsExactly("journal:" + empty);
        } finally {
            jdbc.update("DELETE FROM journal_entries WHERE id = ?", empty);
        }
    }
}
