package com.atharva.erp_telecom.database;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** docs/demo/slice13-upgrade.sql on a database as Hibernate and the earlier scripts left it on the developer's PC. */
@Testcontainers
@SpringBootTest(properties = {
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
class TakeOverIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    private static int databases;

    @Autowired DataSource made;

    private DataSource old;
    private JdbcTemplate jdbc;

    @BeforeEach
    void aDatabaseLikeTheOneOnThePc() throws IOException {
        old = OtherDatabase.create(postgres, "old_" + ++databases);
        jdbc = new JdbcTemplate(old);
        // File 1 never changes, so it stays what Hibernate made on the last day before Flyway.
        jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V1__all_tables.sql")));
        jdbc.execute("""
                DO $$
                DECLARE r RECORD;
                BEGIN
                    FOR r IN SELECT conrelid::regclass AS tab, conname, left(conname, 2) AS kind FROM pg_constraint
                             WHERE connamespace = 'public'::regnamespace AND contype IN ('u', 'f') AND array_length(conkey, 1) = 1
                               AND conname IN (SELECT left(kind || tab || '_' || attname, 63) FROM (
                                   SELECT CASE contype WHEN 'u' THEN 'uk_' ELSE 'fk_' END AS kind, c.relname AS tab, a.attname
                                   FROM pg_constraint o JOIN pg_class c ON c.oid = o.conrelid
                                   JOIN pg_attribute a ON a.attrelid = c.oid AND a.attnum = o.conkey[1]) n) LOOP
                        EXECUTE format('ALTER TABLE %s RENAME CONSTRAINT %I TO %I', r.tab, r.conname, r.kind || md5(r.conname));
                    END LOOP;
                END $$""");
        for (String list : List.of("invoice.status", "journal_entries.event_type", "mediated_usage.status", "orders.status",
                "reconciliation_finding.check_code", "posting_rules.event_type")) {
            String table = list.split("\\.")[0];
            jdbc.execute("ALTER TABLE " + table + " DROP CONSTRAINT " + list.replace('.', '_') + "_check");
        }
        jdbc.execute("ALTER TABLE posting_rules ADD CONSTRAINT posting_rules_event_type_check CHECK (event_type IN ('CREDIT_NOTE_ISSUED'))");
        jdbc.execute("ALTER TABLE invoice ADD COLUMN order_id BIGINT UNIQUE REFERENCES orders");
        jdbc.execute("ALTER TABLE invoice_items ADD COLUMN order_item_id BIGINT REFERENCES order_items");
        jdbc.execute("INSERT INTO roles (role_name) VALUES ('ROLE_OLD')");
    }

    private void runTheScript() throws IOException {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice13-upgrade.sql")));
    }

    private Flyway flyway(boolean takeOver) {
        return Flyway.configure().dataSource(old).baselineOnMigrate(takeOver).baselineVersion("1").load();
    }

    private void anOrderWithStatus(String status) {
        jdbc.execute("ALTER TABLE orders DISABLE TRIGGER ALL");
        jdbc.update("""
                INSERT INTO orders (order_number, status, business_entity_id, created_on, updated_on, total_amount)
                VALUES ('ORD-OLD', ?, 1, NOW(), NOW(), 0)""", status);
    }

    @Test
    void afterwardsItIsTheSameAsANewDatabaseAndKeepsItsData() throws IOException {
        runTheScript();
        flyway(true).migrate();

        assertThat(DatabaseStructure.withNames(old))
                .containsExactlyInAnyOrderElementsOf(DatabaseStructure.withNames(made));
        assertThat(jdbc.queryForList("SELECT role_name FROM roles", String.class)).containsExactly("ROLE_OLD");
        assertThatThrownBy(this::runTheScript).hasMessageContaining("nothing to do");
    }

    @Test
    void theAppDoesNotTakeOverADatabaseByItself() {
        assertThatThrownBy(() -> flyway(false).migrate()).isInstanceOf(FlywayException.class)
                .hasMessageContaining("non-empty schema");
    }

    @Test
    void aValueThatTheCodeDoesNotKnowStopsEverything() {
        anOrderWithStatus("LOST");
        List<String> before = DatabaseStructure.withNames(old);

        assertThatThrownBy(this::runTheScript)
                .hasMessageContaining("orders.status has the value LOST in 1 row(s)");

        assertThat(DatabaseStructure.withNames(old)).isEqualTo(before);
    }

    @Test
    void anOldColumnWithDataStays() throws IOException {
        anOrderWithStatus("PAID");
        jdbc.execute("ALTER TABLE invoice_items DISABLE TRIGGER ALL");
        jdbc.execute("""
                INSERT INTO invoice_items (invoice_item_number, order_item_id, base_amount, quantity, tax_amount, total_amount,
                                           unit_price, created_on, updated_on)
                VALUES ('OLD-1', 7, 1, 1, 0, 1, 1, NOW(), NOW())""");

        runTheScript();

        assertThat(DatabaseStructure.withNames(old)).contains("column invoice_items.order_item_id bigint")
                .doesNotContain("column invoice.order_id bigint");
        assertThat(jdbc.queryForObject("SELECT order_item_id FROM invoice_items", Long.class)).isEqualTo(7);
    }
}
