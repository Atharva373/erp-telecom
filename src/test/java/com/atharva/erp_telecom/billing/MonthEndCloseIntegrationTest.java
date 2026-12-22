package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.jobs.PostingPeriodCloser;
import org.junit.jupiter.api.Test;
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

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Slice 3 step 1: the month-end bill run starts after midnight, so the month it bills must still be
 * open. Uses December 2030 so the real scheduled close jobs never touch these periods.
 */
@Testcontainers(disabledWithoutDocker = true)
@EmbeddedKafka(partitions = 1, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.partitions=1"
})
@Sql(scripts = {"/usage-slice1-seed.sql", "/month-end-seed.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class MonthEndCloseIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired PostingPeriodCloser closer;
    @Autowired BillRunService billRun;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired JdbcTemplate jdbc;

    private String periodStatus(long id) {
        return jdbc.queryForObject("SELECT status FROM posting_periods WHERE id=?", String.class, id);
    }

    @Test
    void periodStaysOpenForTheBillRunThenClosesAndLocksOnPolicy() {
        kafka.send("usage.events.v1", "SUB-1001", """
                {"schemaVersion":1,"eventId":"month-end-1","sourceSystem":"SWITCH-PUNE-01","companyCode":"PHOTON_MH",
                 "subscriberId":"SUB-1001","usageType":"VOICE","quantity":"125","unit":"SECONDS",
                 "occurredAt":"2030-12-10T10:15:30Z"}
                """).join();
        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForObject(
                "SELECT COUNT(*) FROM mediated_usage WHERE source_event_id='month-end-1' AND status='POSTED'",
                Integer.class) == 1);

        // Both close jobs fire in the first hours of 1 January, around the 01:00 bill run.
        closer.softClose(LocalDateTime.parse("2031-01-01T00:05:00"));
        closer.hardLock(LocalDateTime.parse("2031-01-01T02:00:00"));
        assertThat(periodStatus(90)).isEqualTo("OPEN");

        BillRunResult run = billRun.run(LocalDate.parse("2030-12-31"));
        assertThat(run.invoicesCreated()).isEqualTo(1);
        assertThat(run.failed()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM invoice WHERE finance_profile_id=11", String.class))
                .isEqualTo("POSTED");

        // Policy: soft close 2 days after the period ends, hard lock after 7.
        closer.softClose(LocalDateTime.parse("2031-01-03T00:05:00"));
        assertThat(periodStatus(90)).isEqualTo("CLOSED");
        closer.hardLock(LocalDateTime.parse("2031-01-07T02:00:00"));
        assertThat(periodStatus(90)).isEqualTo("CLOSED");
        closer.hardLock(LocalDateTime.parse("2031-01-08T02:00:00"));
        assertThat(periodStatus(90)).isEqualTo("LOCKED");
        assertThat(jdbc.queryForObject("SELECT modified_on IS NOT NULL FROM posting_periods WHERE id=90", Boolean.class)).isTrue();

        // The soft-close job keeps running every 5 minutes; it must not turn LOCKED back into CLOSED.
        closer.softClose(LocalDateTime.parse("2031-01-08T02:05:00"));
        assertThat(periodStatus(90)).isEqualTo("LOCKED");

        // PHOTON_KA ended the same day but has no policy: left alone, and it did not stop PHOTON_MH.
        assertThat(periodStatus(91)).isEqualTo("OPEN");
    }
}
