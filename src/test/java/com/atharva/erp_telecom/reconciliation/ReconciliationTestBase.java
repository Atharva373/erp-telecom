package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillRunService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageOutcome;
import com.atharva.erp_telecom.usage.UsagePipeline;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Clean books for the reconciliation tests, made by the real pipeline and the real bill run: two calls
 * billed on the December invoice, one data session that arrived after the bill run, and one call too
 * short to cost anything. Kafka is not needed, so the listeners stay off.
 */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext   // each subclass gets its own database container, so none may reuse the other's context
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
abstract class ReconciliationTestBase {

    static final LocalDate YEAR_END = LocalDate.parse("2026-12-31");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired JdbcTemplate jdbc;
    @Autowired UsagePipeline pipeline;
    @Autowired BillRunService billRun;
    @Autowired ZoneId ledgerZone;

    @BeforeAll
    void cleanBooks() {
        assertThat(send("call-1", UsageType.VOICE, "125", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.POSTED);  // 12.50
        assertThat(send("call-2", UsageType.VOICE, "60", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.POSTED);   //  6.00
        assertThat(send("call-zero", UsageType.SMS, "0.01", UsageUnit.COUNT)).isEqualTo(UsageOutcome.ZERO_RATED);
        assertThat(billRun.run(YEAR_END).failed()).isZero();
        // 0.14999990 MB is stored as 0.150000. Rated exactly it costs 0.01; from the stored value, 0.02.
        assertThat(send("late", UsageType.DATA, "153.5999", UsageUnit.KB)).isEqualTo(UsageOutcome.POSTED);
    }

    UsageOutcome send(String eventId, UsageType type, String quantity, UsageUnit unit) {
        return pipeline.handle(new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "SUB-1001", type,
                new BigDecimal(quantity), unit, Instant.parse("2026-12-10T10:15:30Z")));
    }
}
