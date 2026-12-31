package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Slice 3 step 4. Each test breaks one thing in clean books and expects exactly that finding and no
 * other, which also proves the seven other checks do not raise a false alarm. The breakage is rolled
 * back after each test.
 */
@Transactional
class RecordChecksIntegrationTest extends ReconciliationTestBase {

    private static final String INVOICE = "invoice:INV-PHOTON_MH-000001";

    @Autowired RecordChecks checks;

    private List<String> findings(LocalDate asOf) {
        return checks.run(ReconciliationScope.of(asOf, Instant.now(), ledgerZone)).stream()
                .map(f -> f.check().name().substring(0, 2) + " " + f.recordRef() + " " + f.message())
                .toList();
    }

    private List<String> findings() {
        return findings(YEAR_END);
    }

    private void breakIt(String sql) {
        assertThat(jdbc.update(sql)).isEqualTo(1);
    }

    private void insertRejected(String eventId) {
        insertRejected(eventId, 7, "No contract");
    }

    private void insertRejected(String eventId, int offset, String reason) {
        assertThat(jdbc.update("""
                INSERT INTO rejected_usage (original_topic, original_partition, original_offset, original_timestamp,
                                            source_system, source_event_id, reason, recorded_on)
                VALUES ('usage.events.v1', 0, ?, TIMESTAMPTZ '2026-12-10T10:15:30Z' + ? * INTERVAL '1 minute',
                        ?, ?, ?, NOW())
                """, offset, offset, eventId == null ? null : "SW1", eventId, reason)).isEqualTo(1);
    }

    @Test
    void cleanBooksGiveNoFindings() {
        assertThat(findings()).isEmpty();
    }

    @Test
    void c1RejectedEvent() {
        insertRejected("lost");
        assertThat(findings()).containsExactly("C1 rejected:event:SW1:lost Rejected 1 time(s): No contract");
    }

    @Test
    void c1EventSentSeveralTimesIsOneFindingWithTheNewestReason() {
        insertRejected("lost", 9, "No charge plan");   // newest message, saved first
        insertRejected("lost", 7, "No contract");
        insertRejected("lost", 8, "No contract");
        insertRejected("other", 10, "No contract");
        assertThat(findings()).containsExactlyInAnyOrder(
                "C1 rejected:event:SW1:lost Rejected 3 time(s): No charge plan",
                "C1 rejected:event:SW1:other Rejected 1 time(s): No contract");
    }

    @Test
    void c1UnreadableMessagesStaySeparate() {
        insertRejected(null, 7, "Not JSON");
        insertRejected(null, 8, null);
        assertThat(findings()).hasSize(2)
                .allSatisfy(f -> assertThat(f).startsWith("C1 rejected:message:"))
                .anySatisfy(f -> assertThat(f).endsWith("Unreadable message rejected: Not JSON"))
                .anySatisfy(f -> assertThat(f).endsWith("Unreadable message rejected: no reason recorded"));
    }

    @Test
    void c1IsSettledOnceTheEventBecameUsage() {
        insertRejected("call-1");
        assertThat(findings()).isEmpty();
    }

    @Test
    void c2AmountNotFromQuantityAndRate() {
        // The rate, not the amount, so that journal and invoice still agree with the usage.
        breakIt("UPDATE mediated_usage SET rate_per_unit = 0.2 WHERE source_event_id = 'call-1'");
        assertThat(findings()).singleElement().asString().startsWith("C2 usage:SW1:call-1");
    }

    @Test
    void c2UsageOlderThanThePriceTableIsCheckedThroughItsContract() {
        breakIt("UPDATE mediated_usage SET usage_rate_id = NULL WHERE source_event_id = 'call-1'");
        assertThat(findings()).isEmpty();
    }

    @Test
    void c2NoPriceForTheUsageDate() {
        breakIt("UPDATE usage_rate SET effective_from = '2026-12-11' WHERE usage_type = 'DATA'");
        assertThat(findings()).singleElement().asString().startsWith("C2 usage:SW1:late")
                .endsWith("there is no DATA price for 2026-12-10");
    }

    @Test
    void c3ConflictingPayload() {
        breakIt("INSERT INTO usage_conflict (source_system, source_event_id, payload_hash, received_on, status) "
                + "VALUES ('SW1', 'call-1', 'x', NOW(), 'OPEN')");
        assertThat(findings()).singleElement().asString().startsWith("C3 usage:SW1:call-1 1 different version(s)");
        breakIt("UPDATE usage_conflict SET status = 'DISMISSED'");
        assertThat(findings()).isEmpty();
    }

    @Test
    void c4RatedButNotPostedAfterTheGracePeriod() {
        jdbc.update("DELETE FROM journal_entry_lines WHERE journal_entry_id = (SELECT journal_entry_id FROM mediated_usage WHERE source_event_id = 'late')");
        breakIt("DELETE FROM journal_entries WHERE source_transaction_id = 'SW1:late'");
        breakIt("UPDATE mediated_usage SET status = 'RATED', journal_entry_id = NULL WHERE source_event_id = 'late'");
        assertThat(findings()).isEmpty();   // seconds old: may still be in progress

        breakIt("UPDATE mediated_usage SET created_on = created_on - INTERVAL '16 minutes' WHERE source_event_id = 'late'");
        assertThat(findings()).containsExactly("C4 usage:SW1:late Rated but never posted to the ledger");
    }

    @Test
    void c5JournalWithAnotherAmount() {
        breakIt("UPDATE journal_entries SET total_debit = 99, total_credit = 99 WHERE source_transaction_id = 'SW1:call-1'");
        assertThat(findings()).singleElement().asString().startsWith("C5 usage:SW1:call-1").endsWith("has another amount");
    }

    @Test
    void c5ReversedJournal() {
        breakIt("UPDATE journal_entries SET reversed = true WHERE source_transaction_id = 'SW1:call-1'");
        assertThat(findings()).singleElement().asString().startsWith("C5 usage:SW1:call-1").endsWith("was reversed");
    }

    @Test
    void c5JournalOnAnotherBillingAccount() {
        breakIt("UPDATE journal_entries SET finance_profile_id = '12' WHERE source_transaction_id = 'SW1:call-1'");
        assertThat(findings()).singleElement().asString().startsWith("C5 usage:SW1:call-1").endsWith("is on billing account 12");
    }

    @Test
    void c5MissingJournalAndJournalWithoutUsage() {
        // Renaming the key loses the journal for its usage and leaves a journal nobody claims.
        breakIt("UPDATE journal_entries SET idempotency_key = 'X' WHERE source_transaction_id = 'SW1:call-1'");
        assertThat(findings()).hasSize(2)
                .anySatisfy(f -> assertThat(f).startsWith("C5 journal:").contains("Usage journal without usage: SW1:call-1"))
                .anySatisfy(f -> assertThat(f).isEqualTo("C5 usage:SW1:call-1 Marked posted but has no journal"));
    }

    @Test
    void c6UsageTheBillRunMissedButNotLateUsage() {
        // "late" was used in December and arrived after the bill run. Arrival on 5 January means the
        // January invoice, so it is overdue 2 days after 31 January and not before.
        breakIt("UPDATE mediated_usage SET created_on = '2027-01-05 09:00:00' WHERE source_event_id = 'late'");
        assertThat(findings(LocalDate.parse("2027-02-01"))).isEmpty();
        assertThat(findings(LocalDate.parse("2027-02-02"))).singleElement().asString().startsWith("C6 usage:SW1:late");

        // Arrived in December: the December bill run should have taken it.
        breakIt("UPDATE mediated_usage SET created_on = '2026-12-11 09:00:00' WHERE source_event_id = 'late'");
        assertThat(findings(LocalDate.parse("2027-01-01"))).isEmpty();
        assertThat(findings(LocalDate.parse("2027-01-02"))).singleElement().asString().startsWith("C6 usage:SW1:late");
    }

    @Test
    void c7SubtotalIsNotTheSumOfItsUsage() {
        breakIt("UPDATE invoice SET sub_total = 20");
        assertThat(findings()).containsExactly("C7 " + INVOICE + " Subtotal is not the sum of its 2 usage record(s) and 0 fee line(s)");
    }

    @Test
    void c7BilledUsageWhoseInvoiceDoesNotExist() {
        breakIt("UPDATE mediated_usage SET status = 'BILLED', billed_invoice_id = 999 WHERE source_event_id = 'late'");
        assertThat(findings()).containsExactly("C7 usage:SW1:late Invoice id 999 does not exist");
    }

    @Test
    void c8InvoiceStuckInIssuedAfterTheGracePeriod() {
        breakIt("UPDATE invoice SET status = 'ISSUED'");
        assertThat(findings()).isEmpty();
        breakIt("UPDATE invoice SET created_on = created_on - INTERVAL '16 minutes'");
        assertThat(findings()).containsExactly("C8 " + INVOICE + " Issued but not marked posted");
    }

    @Test
    void c8JournalWithAnotherAmount() {
        breakIt("UPDATE journal_entries SET total_debit = 99, total_credit = 99 WHERE event_type = 'INVOICE_GENERATED'");
        assertThat(findings()).singleElement().asString().startsWith("C8 " + INVOICE).endsWith("has another amount");
    }

    @Test
    void recordsAfterTheAsOfDateAreLeftOut() {
        insertRejected("lost");
        breakIt("UPDATE invoice SET sub_total = 20");
        assertThat(findings(LocalDate.parse("2026-12-09"))).isEmpty();
    }
}
