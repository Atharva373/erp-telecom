package com.atharva.erp_telecom.billing;

import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Slice 2 step 4: the bill run on real PostgreSQL, fed by usage that went through the real Kafka
 * pipeline. Skipped, not failed, when Docker is not running.
 *
 * Account 11 (Maharashtra, cycle day 1) is billed on 2026-12-31: CGST + SGST.
 * Account 12 (Karnataka, cycle day 15) is billed on 2027-01-14: IGST. The two never share a run date,
 * so the tests do not depend on each other's order.
 */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 1, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.partitions=1"
})
@Sql(scripts = {"/usage-slice1-seed.sql", "/billing-seed.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class BillRunIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired BillRunService billRun;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired DevBillingController devBilling;

    private void sendAndAwaitPosted(String eventId, String subscriberId, String seconds) {
        kafka.send("usage.events.v1", subscriberId, """
                {"schemaVersion":1,"eventId":"%s","sourceSystem":"SWITCH-PUNE-01","companyCode":"PHOTON_MH",
                 "subscriberId":"%s","usageType":"VOICE","quantity":"%s","unit":"SECONDS",
                 "occurredAt":"2026-12-10T10:15:30Z"}
                """.formatted(eventId, subscriberId, seconds)).join();
        await().atMost(Duration.ofSeconds(30)).until(() -> "POSTED".equals(usageStatus(eventId)));
    }

    private String usageStatus(String eventId) {
        List<String> s = jdbc.queryForList("SELECT status FROM mediated_usage WHERE source_event_id=?", String.class, eventId);
        return s.isEmpty() ? null : s.get(0);
    }

    private List<Map<String, Object>> invoicesOf(long account) {
        return jdbc.queryForList("SELECT * FROM invoice WHERE finance_profile_id=?", account);
    }

    private List<String> journalLines(Object journalId) {
        return jdbc.queryForList(
                "SELECT account_code, entry_type, amount FROM journal_entry_lines WHERE journal_entry_id=? ORDER BY sort_order",
                journalId).stream()
                .map(l -> l.get("account_code") + " " + l.get("entry_type") + " " + ((BigDecimal) l.get("amount")).toPlainString())
                .toList();
    }

    /** Net 1150 for one billing account: usage accruals (DR) minus invoices (CR). */
    private BigDecimal unbilledBalance(String account) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN l.entry_type='DEBIT' THEN l.amount ELSE -l.amount END), 0)
                FROM journal_entry_lines l JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code='1150' AND j.finance_profile_id=?
                """, BigDecimal.class, account);
    }

    @Test
    @WithMockUser(roles = "ADMIN") // step 5 calls the ADMIN-only dev controller
    void billsPostedUsageOnceClearsUnbilledAndResumesAfterACrash() {
        sendAndAwaitPosted("bill-1", "SUB-1001", "125");   // 12.50
        sendAndAwaitPosted("bill-2", "SUB-1001", "60");    //  6.00
        assertThat(unbilledBalance("11")).isEqualByComparingTo("18.50");

        assertThat(billRun.run(LocalDate.parse("2026-12-30")).accountsDue()).isZero();

        BillRunResult first = billRun.run(LocalDate.parse("2026-12-31"));
        assertThat(first.invoicesCreated()).isEqualTo(1);
        assertThat(first.failed()).isZero();

        Map<String, Object> inv = invoicesOf(11).get(0);
        assertThat(inv.get("status")).isEqualTo("POSTED");
        assertThat(inv.get("cycle_start").toString()).isEqualTo("2026-12-01");
        assertThat(inv.get("cycle_end").toString()).isEqualTo("2026-12-31");
        assertThat((BigDecimal) inv.get("sub_total")).isEqualByComparingTo("18.50");
        // 18% of 18.50 = 3.33; CGST takes the rounded half 1.665 -> 1.67, SGST the remaining 1.66.
        assertThat((BigDecimal) inv.get("cgst_amount")).isEqualByComparingTo("1.67");
        assertThat((BigDecimal) inv.get("sgst_amount")).isEqualByComparingTo("1.66");
        assertThat((BigDecimal) inv.get("total_amount")).isEqualByComparingTo("21.83");
        assertThat(inv.get("invoice_number").toString()).startsWith("INV-PHOTON_MH-");

        Map<String, Object> line = jdbc.queryForMap("SELECT * FROM invoice_items WHERE invoice_id=?", inv.get("invoice_id"));
        assertThat(line.get("usage_type")).isEqualTo("VOICE");
        assertThat(line.get("quantity")).isEqualTo(2);
        assertThat((BigDecimal) line.get("usage_quantity")).isEqualByComparingTo("185");

        assertThat(journalLines(inv.get("journal_entry_id")))
                .containsExactly("1100 DEBIT 21.83", "1150 CREDIT 18.50", "2210 CREDIT 1.67", "2220 CREDIT 1.66");
        assertThat(unbilledBalance("11")).isEqualByComparingTo("0");
        assertThat(usageStatus("bill-1")).isEqualTo("BILLED");
        assertThat(usageStatus("bill-2")).isEqualTo("BILLED");

        // Running the same date again creates nothing.
        BillRunResult second = billRun.run(LocalDate.parse("2026-12-31"));
        assertThat(second.invoicesCreated()).isZero();
        assertThat(second.skipped()).isEqualTo(1);
        assertThat(invoicesOf(11)).hasSize(1);

        // Crash after transaction A: the invoice is ISSUED and has no journal id. The next run posts it,
        // and the ledger key returns the journal that already exists instead of writing a second one.
        Object journalId = inv.get("journal_entry_id");
        jdbc.update("UPDATE invoice SET status='ISSUED', journal_entry_id=NULL WHERE invoice_id=?", inv.get("invoice_id"));
        BillRunResult resume = billRun.run(LocalDate.parse("2026-12-31"));
        assertThat(resume.resumed()).isEqualTo(1);
        Map<String, Object> after = invoicesOf(11).get(0);
        assertThat(after.get("status")).isEqualTo("POSTED");
        assertThat(after.get("journal_entry_id")).isEqualTo(journalId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE event_type='INVOICE_GENERATED' AND finance_profile_id='11'",
                Integer.class)).isEqualTo(1);

        // Step 5: the dev endpoints Postman uses.
        BillRunResult viaRest = devBilling.run(LocalDate.parse("2026-12-31"));
        assertThat(viaRest.invoicesCreated()).isZero();
        var view = devBilling.invoice(after.get("invoice_number").toString());
        assertThat(view.getStatusCode().value()).isEqualTo(200);
        assertThat(view.getBody()).containsEntry("status", com.atharva.erp_telecom.invoicing.enums.InvoiceStatus.POSTED);
        @SuppressWarnings("unchecked")
        Map<String, Object> journal = (Map<String, Object>) view.getBody().get("journal");
        assertThat(journal.get("balanced")).isEqualTo(true);
        assertThat((List<?>) journal.get("lines")).hasSize(4);
        assertThat((List<?>) view.getBody().get("lines")).hasSize(1);
        assertThat(devBilling.invoice("INV-NOPE").getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void twoConcurrentRunsCreateOneIgstInvoice() throws Exception {
        sendAndAwaitPosted("bill-igst", "SUB-2001", "125");   // 12.50, used in December, billed in January

        LocalDate runDate = LocalDate.parse("2027-01-14");      // closes Dec 15 to Jan 14 for cycle day 15
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<BillRunResult> a = CompletableFuture.supplyAsync(() -> { waitFor(start); return billRun.run(runDate); });
        CompletableFuture<BillRunResult> b = CompletableFuture.supplyAsync(() -> { waitFor(start); return billRun.run(runDate); });
        start.countDown();

        BillRunResult ra = a.get();
        BillRunResult rb = b.get();
        assertThat(ra.invoicesCreated() + rb.invoicesCreated()).isEqualTo(1);
        assertThat(ra.failed() + rb.failed()).isZero();

        List<Map<String, Object>> invs = invoicesOf(12);
        assertThat(invs).hasSize(1);
        Map<String, Object> inv = invs.get(0);
        assertThat((BigDecimal) inv.get("igst_amount")).isEqualByComparingTo("2.25");
        assertThat((BigDecimal) inv.get("cgst_amount")).isEqualByComparingTo("0");
        assertThat(journalLines(inv.get("journal_entry_id")))
                .containsExactly("1100 DEBIT 14.75", "1150 CREDIT 12.50", "2230 CREDIT 2.25");
        assertThat(unbilledBalance("12")).isEqualByComparingTo("0");
    }

    private static void waitFor(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
