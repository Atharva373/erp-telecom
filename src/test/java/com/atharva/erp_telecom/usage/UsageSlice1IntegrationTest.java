package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.accounting.engine.builder.JournalBuilder;
import com.atharva.erp_telecom.accounting.engine.context.PostingContext;
import com.atharva.erp_telecom.accounting.engine.context.PostingVariableKey;
import com.atharva.erp_telecom.accounting.engine.resolver.PostingRuleResolver;
import com.atharva.erp_telecom.accounting.enums.AccountingEventType;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Slice 1 end to end: Kafka message -> mediation -> rating -> journal, on real PostgreSQL
 * (Testcontainers) and an in-process Kafka broker. Skipped, not failed, when Docker is not running.
 *
 * Ordering trick: all messages use the same key, so they land on one partition and are
 * consumed in order. When the last ("sentinel") event is POSTED, every earlier message,
 * including the duplicates, has been fully processed.
 */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 1, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.partitions=1"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class UsageSlice1IntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    private static final String TOPIC = "usage.events.v1";

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmbeddedKafkaBroker broker;
    @Autowired DevUsageController devController;
    @Autowired PostingRuleResolver ruleResolver;
    @Autowired JournalBuilder journalBuilder;
    @Autowired PostingPeriodRepository periods;
    @Autowired TransactionTemplate tx;

    private static String json(String eventId, String subscriberId, String quantity) {
        return """
                {"schemaVersion":1,"eventId":"%s","sourceSystem":"SWITCH-PUNE-01","companyCode":"PHOTON_MH",
                 "subscriberId":"%s","usageType":"VOICE","quantity":"%s","unit":"SECONDS",
                 "occurredAt":"2026-12-10T10:15:30Z"}
                """.formatted(eventId, subscriberId, quantity);
    }

    private void send(String eventId, String subscriberId, String quantity) {
        kafka.send(TOPIC, "SUB-1001", json(eventId, subscriberId, quantity)).join();
    }

    private void awaitPosted(String eventId) {
        await().atMost(Duration.ofSeconds(30)).until(() -> "POSTED".equals(status(eventId)));
    }

    private String status(String eventId) {
        List<String> s = jdbc.queryForList(
                "SELECT status FROM mediated_usage WHERE source_system='SWITCH-PUNE-01' AND source_event_id=?",
                String.class, eventId);
        return s.isEmpty() ? null : s.get(0);
    }

    private int journalCount(String eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE idempotency_key=?", Integer.class,
                "PHOTON_MH:UNBILLED_REVENUE_ACCRUED:SWITCH-PUNE-01:" + eventId);
    }

    @Test
    void oneEventDeliveredTwiceGivesExactlyOneBalancedJournal() {
        send("evt-A", "SUB-1001", "125");
        send("evt-A", "SUB-1001", "125");      // redelivery
        send("evt-A-sentinel", "SUB-1001", "1");
        awaitPosted("evt-A-sentinel");

        assertThat(status("evt-A")).isEqualTo("POSTED");
        assertThat(journalCount("evt-A")).isEqualTo(1);

        Map<String, Object> je = jdbc.queryForMap(
                "SELECT id, total_debit, total_credit, finance_profile_id FROM journal_entries WHERE idempotency_key=?",
                "PHOTON_MH:UNBILLED_REVENUE_ACCRUED:SWITCH-PUNE-01:evt-A");
        assertThat((BigDecimal) je.get("total_debit")).isEqualByComparingTo("12.50");
        assertThat((BigDecimal) je.get("total_credit")).isEqualByComparingTo("12.50");
        assertThat(je.get("finance_profile_id")).isEqualTo("11");

        List<Map<String, Object>> lines = jdbc.queryForList(
                "SELECT account_code, entry_type, amount FROM journal_entry_lines WHERE journal_entry_id=? ORDER BY sort_order",
                je.get("id"));
        assertThat(lines).extracting(l -> l.get("account_code") + " " + l.get("entry_type"))
                .containsExactly("1150 DEBIT", "4100 CREDIT");
    }

    @Test
    void sameEventIdWithDifferentQuantityKeepsFirstVersionAndIsFlagged() {
        send("evt-C", "SUB-1001", "125");
        send("evt-C", "SUB-1001", "999");      // conflicting redelivery
        send("evt-C-sentinel", "SUB-1001", "1");
        awaitPosted("evt-C-sentinel");

        assertThat(journalCount("evt-C")).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT amount, payload_mismatch_count FROM mediated_usage WHERE source_event_id='evt-C'");
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("12.50");
        assertThat(((Number) row.get("payload_mismatch_count")).intValue()).isEqualTo(1);
    }

    @Test
    void unknownSubscriberGoesToDeadLetterTopicWithoutAJournal() {
        Map<String, Object> props = KafkaTestUtils.consumerProps("dlt-check", "false", broker);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        // consumerProps() defaults the key deserializer to Integer; our keys are subscriber ids
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        try (Consumer<String, String> consumer =
                     new DefaultKafkaConsumerFactory<String, String>(props).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(consumer, TOPIC + ".DLT");

            send("evt-X", "SUB-UNKNOWN", "60");

            ConsumerRecord<String, String> dead =
                    KafkaTestUtils.getSingleRecord(consumer, TOPIC + ".DLT", Duration.ofSeconds(30));
            assertThat(dead.value()).contains("evt-X");
            assertThat(status("evt-X")).isNull();
            assertThat(journalCount("evt-X")).isZero();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void devEndpointsPublishAnEventAndShowTheJournal() throws Exception {
        var sent = devController.publish(json("evt-D", "SUB-1001", "125"));
        assertThat(sent.getStatusCode().value()).isEqualTo(202);
        assertThat(sent.getBody()).containsEntry("key", "SUB-1001");
        awaitPosted("evt-D");

        var found = devController.status("SWITCH-PUNE-01", "evt-D");
        assertThat(found.getStatusCode().value()).isEqualTo(200);
        Map<String, Object> journal = (Map<String, Object>) found.getBody().get("journal");
        assertThat(journal.get("balanced")).isEqualTo(true);
        assertThat((List<Map<String, Object>>) journal.get("lines")).hasSize(2);

        assertThat(devController.status("SWITCH-PUNE-01", "nope").getStatusCode().value()).isEqualTo(404);
    }

    /**
     * Slice 2 step 1: the seeded INVOICE_GENERATED rule turns an invoice into a balanced journal
     * that clears 1150 into 1100 and never touches 4100. Nothing is saved; only the rule is checked.
     */
    @Test
    void seededInvoiceRuleBuildsBalancedJournalForIntraAndInterStateGst() {
        List<String> intra = buildInvoiceJournal("12.50", "1.13", "1.12", "0");
        assertThat(intra).containsExactly("1100 DEBIT 14.75", "1150 CREDIT 12.50",
                "2210 CREDIT 1.13", "2220 CREDIT 1.12");

        List<String> inter = buildInvoiceJournal("12.50", "0", "0", "2.25");
        assertThat(inter).containsExactly("1100 DEBIT 14.75", "1150 CREDIT 12.50", "2230 CREDIT 2.25");
    }

    private List<String> buildInvoiceJournal(String net, String cgst, String sgst, String igst) {
        return tx.execute(status -> {
            PostingContext ctx = PostingContext.builder()
                    .sourceTransactionId("INV-TEST").sourceSystem("BILLRUN").companyCode("PHOTON_MH")
                    .currencyCode("INR").eventType(AccountingEventType.INVOICE_GENERATED)
                    .postingDate(LocalDateTime.of(2026, 12, 31, 23, 0)).financeProfileId("11")
                    .build();
            BigDecimal tax = new BigDecimal(cgst).add(new BigDecimal(sgst)).add(new BigDecimal(igst));
            ctx.putVar(PostingVariableKey.AMOUNT, new BigDecimal(net));
            ctx.putVar(PostingVariableKey.TAX_AMOUNT, tax);
            ctx.putVar(PostingVariableKey.CGST_AMOUNT, new BigDecimal(cgst));
            ctx.putVar(PostingVariableKey.SGST_AMOUNT, new BigDecimal(sgst));
            ctx.putVar(PostingVariableKey.IGST_AMOUNT, new BigDecimal(igst));

            JournalEntryEntity je = journalBuilder.build(ctx, ruleResolver.resolveRule(ctx),
                    periods.findByCompany_CompanyCodeAndFiscalYearAndPostingPeriod("PHOTON_MH", 2026, 12).orElseThrow());

            assertThat(je.getTotalDebit()).isEqualByComparingTo(je.getTotalCredit());
            return je.getLines().stream()
                    .map(l -> l.getAccountCode() + " " + l.getEntryType() + " " + l.getAmount().toPlainString())
                    .toList();
        });
    }
}
