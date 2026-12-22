package com.atharva.erp_telecom.reconciliation;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Slice 3 step 2: every message in the dead-letter topic ends up in rejected_usage, once. */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 1, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.partitions=1"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class RejectedUsageIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    private static final String TOPIC = "usage.events.v1";

    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;
    @Autowired RejectedUsageListener listener;

    private static String unknownSubscriber(String eventId) {
        return """
                {"schemaVersion":1,"eventId":"%s","sourceSystem":"SWITCH-PUNE-01","companyCode":"PHOTON_MH",
                 "subscriberId":"SUB-UNKNOWN","usageType":"VOICE","quantity":"60","unit":"SECONDS",
                 "occurredAt":"2026-12-10T10:15:30Z"}
                """.formatted(eventId);
    }

    private List<Map<String, Object>> rowsWithKey(String key) {
        return jdbc.queryForList("SELECT * FROM rejected_usage WHERE message_key=?", key);
    }

    private Map<String, Object> awaitRow(String key) {
        await().atMost(Duration.ofSeconds(30)).until(() -> rowsWithKey(key).size() == 1);
        return rowsWithKey(key).get(0);
    }

    @Test
    void readableEventIsSavedWithItsIdsPositionAndReason() {
        long offset = kafka.send(TOPIC, "k-unknown", unknownSubscriber("rej-1")).join().getRecordMetadata().offset();

        Map<String, Object> row = awaitRow("k-unknown");
        assertThat(row.get("source_system")).isEqualTo("SWITCH-PUNE-01");
        assertThat(row.get("source_event_id")).isEqualTo("rej-1");
        assertThat(row.get("original_topic")).isEqualTo(TOPIC);
        assertThat(row.get("original_offset")).isEqualTo(offset);
        assertThat(row.get("payload").toString()).isEqualTo(unknownSubscriber("rej-1"));
        assertThat(row.get("reason").toString())
                .startsWith("InvalidUsageEventException: No ACTIVE contract for subscriberId=SUB-UNKNOWN");
    }

    @Test
    void unreadableMessagesAreSavedWithoutIds() {
        kafka.send(TOPIC, "k-broken", "{not json").join();
        kafka.send(TOPIC, "k-nul", "bad \u0000 byte").join();   // Postgres text rejects NUL

        assertThat(awaitRow("k-broken").get("source_event_id")).isNull();
        assertThat(awaitRow("k-nul").get("payload")).isEqualTo("bad \uFFFD byte");
    }

    @Test
    void messagePutOnTheDeadLetterTopicByHandUsesItsOwnPosition() {
        kafka.send(TOPIC + ".DLT", "k-manual", unknownSubscriber("rej-manual")).join();
        assertThat(awaitRow("k-manual").get("original_topic")).isEqualTo(TOPIC + ".DLT");
    }

    @Test
    void redeliveryIsSavedOnceButAReusedOffsetIsANewRejection() {
        listener.onMessage(record("k-repeat", 1_000L));
        listener.onMessage(record("k-repeat", 1_000L));
        assertThat(rowsWithKey("k-repeat")).hasSize(1);

        listener.onMessage(record("k-repeat", 2_000L));   // topic recreated: same offset, later timestamp
        assertThat(rowsWithKey("k-repeat")).hasSize(2);
    }

    @Test
    void springsOwnReasonIsSavedWithoutTheListenerSignature() {
        // The header Spring wrote before the pipeline added its own reason (slice 3 step 2).
        ConsumerRecord<String, String> old = record("k-old", 3_000L);
        old.headers().add(KafkaHeaders.DLT_EXCEPTION_MESSAGE, ("Listener method 'public void com.atharva.erp_telecom.usage"
                + ".UsageEventListener.onMessage(org.apache.kafka.clients.consumer.ConsumerRecord<java.lang.String, "
                + "java.lang.String>)' threw exception; No ACTIVE contract for subscriberId=SUB-UNKNOWN")
                .getBytes(StandardCharsets.UTF_8));
        listener.onMessage(old);
        assertThat(rowsWithKey("k-old").get(0).get("reason"))
                .isEqualTo("No ACTIVE contract for subscriberId=SUB-UNKNOWN");
    }

    @Test
    void databaseFailureIsRetriedUntilTheRejectionIsSaved() throws Exception {
        jdbc.execute("ALTER TABLE rejected_usage RENAME TO rejected_usage_away");
        try {
            kafka.send(TOPIC, "k-outage", unknownSubscriber("rej-outage")).join();
            Thread.sleep(6_000);   // longer than the shared handler's three retries, 1 s apart
        } finally {
            jdbc.execute("ALTER TABLE rejected_usage_away RENAME TO rejected_usage");
        }
        assertThat(awaitRow("k-outage").get("source_event_id")).isEqualTo("rej-outage");
    }

    private static ConsumerRecord<String, String> record(String key, long timestamp) {
        return new ConsumerRecord<>("replayed-topic", 0, 5L, timestamp, TimestampType.CREATE_TIME,
                0, 0, key, "{}", new RecordHeaders(), Optional.empty());
    }
}
