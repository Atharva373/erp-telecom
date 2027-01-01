package com.atharva.erp_telecom.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The load test itself, small: it says OK when all is well, and finds a charge that is wrong. */
@Testcontainers(disabledWithoutDocker = true)
@DirtiesContext
@ActiveProfiles({"demo", "load"})
@EmbeddedKafka(partitions = 3, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "photon.load.customers=10"
})
class LoadTestIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @LocalServerPort int port;
    @Autowired EmbeddedKafkaBroker kafka;
    @Autowired JdbcTemplate jdbc;

    private LoadTest test() {
        return new LoadTest(new LoadTest.Settings(kafka.getBrokersAsString(), "usage.events.v1", postgres.getJdbcUrl(),
                postgres.getUsername(), postgres.getPassword(), "http://localhost:" + port, "photon-demo", 10, 500,
                Duration.ofSeconds(20)));
    }

    @Test
    void fiveHundredRecordsAreChargedOnceAndTheMonthEndBalances() throws Exception {
        LoadTest.Report report = test().run();
        assertThat(report.problems()).isEmpty();
        assertThat(report.copies()).isEqualTo(25);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM invoice_items l JOIN invoice i ON i.invoice_id = l.invoice_id "
                + "WHERE i.total_amount > 0 AND l.fee_type IS NULL", Long.class)).isGreaterThan(20);

        // The check itself: one wrong amount among 500 is found.
        jdbc.update("UPDATE mediated_usage SET amount = amount + 0.01 WHERE source_event_id = 'R7'");
        try (Connection db = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            assertThat(test().chargeProblems(db)).containsExactly("records with a missing or wrong amount: 1 instead of 0");
        }

        // A second run needs an empty database.
        assertThatThrownBy(() -> test().run()).hasMessageContaining("down -v");
    }
}
