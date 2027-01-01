package com.atharva.erp_telecom.database;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The files in db/migration give exactly the tables that the code asks for. Hibernate's own check at start does not see
 * a missing list of allowed values, unique key, index or NOT NULL.
 *
 * When this fails after a change to an entity, add the next file to db/migration. Never change one that is merged.
 */
@Testcontainers
@SpringBootTest(properties = {
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
@Import(HibernateTables.class)
class MigrationsFitTheCodeIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired DataSource migrated;
    @Autowired Flyway flyway;
    @Autowired HibernateTables hibernate;

    @Test
    void theFilesGiveTheTablesThatTheCodeAsksFor() {
        DataSource expected = OtherDatabase.create(postgres, "from_the_code");
        hibernate.createIn(expected);

        List<String> lines = new ArrayList<>(DatabaseStructure.withoutNames(expected));
        assertThat(lines).hasSizeGreaterThan(500);
        // The code reads these with SQL, so Hibernate does not know them.
        Stream.of("order", "contract", "billing_account", "payment")
                .forEach(number -> lines.add("sequence " + number + "_number_seq increment 1"));
        lines.addAll(List.of("column document_counter.company_code character varying(50) not null",
                "column document_counter.financial_year character varying(4) not null",
                "column document_counter.kind character varying(20) not null",
                "column document_counter.last_number bigint not null",
                "constraint on document_counter: PRIMARY KEY (company_code, financial_year, kind)"));
        assertThat(DatabaseStructure.withoutNames(migrated)).containsExactlyInAnyOrderElementsOf(lines);
    }

    @Test
    void aSecondStartChangesNothing() {
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }
}
