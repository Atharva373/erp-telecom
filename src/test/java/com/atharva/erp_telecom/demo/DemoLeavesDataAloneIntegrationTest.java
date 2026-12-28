package com.atharva.erp_telecom.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/** Without the profile demo there is no demo data, and a database with any customer in it is not touched either way. */
@Testcontainers(disabledWithoutDocker = true)
@DirtiesContext
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
class DemoLeavesDataAloneIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired JdbcTemplate jdbc;
    @Autowired ApplicationContext context;

    @Test
    void anotherProfileMakesNothing() {
        assertThat(context.getBeansOfType(DemoData.class)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM companies", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Long.class)).isZero();
    }

    @Test
    void aDatabaseWithACustomerIsNotFilled() {
        jdbc.update("""
                INSERT INTO business_entity (business_entity_id, entity_type, legal_name, created_on, modified_on)
                VALUES (1, 'INDIVIDUAL', 'Somebody', NOW(), NOW())""");
        // Without helpers: DemoData must return before it needs them.
        new DemoData(jdbc, null, null, null).run(null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM companies", Long.class)).isZero();
    }
}
