package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Usage is charged at the price of the day it was used. The seed has 0.10 for every type since 2000. */
class UsageRateIntegrationTest extends ReconciliationTestBase {

    private static final String BEFORE_MIDNIGHT = "2026-12-15T18:29:59Z";   // 15 Dec 23:59:59 in India
    private static final String MIDNIGHT = "2026-12-15T18:30:00Z";          // 16 Dec 00:00:00 in India

    @AfterEach
    void onlyTheSeedPrices() {
        jdbc.update("DELETE FROM usage_rate WHERE created_by <> 'seed'");
    }

    private void price(UsageType type, String rate, String from) {
        jdbc.update("""
                INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on)
                VALUES (1, ?, ?, CAST(? AS date), 'Test', 'test', NOW())
                """, type.name(), new BigDecimal(rate), from);
    }

    private BigDecimal charge(String eventId, UsageType type, UsageUnit unit, String occurredAt) {
        pipeline.handle(new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "SUB-1001", type,
                new BigDecimal("60"), unit, Instant.parse(occurredAt)));
        return jdbc.queryForObject("SELECT amount FROM mediated_usage WHERE source_event_id = ?", BigDecimal.class, eventId);
    }

    private BigDecimal call(String eventId, String occurredAt) {
        return charge(eventId, UsageType.VOICE, UsageUnit.SECONDS, occurredAt);
    }

    @Test
    void lateUsageGetsThePriceOfItsDayAndThePriceChangesAtMidnightInIndia() {
        price(UsageType.VOICE, "0.12", "2026-12-16");

        assertThat(call("first-new", MIDNIGHT)).isEqualByComparingTo("7.20");
        assertThat(call("last-old", BEFORE_MIDNIGHT)).isEqualByComparingTo("6.00");
        assertThat(jdbc.queryForList("""
                SELECT r.rate_per_unit = m.rate_per_unit AND r.usage_type = m.usage_type
                FROM mediated_usage m JOIN usage_rate r ON r.id = m.usage_rate_id
                WHERE m.source_event_id IN ('first-new', 'last-old')
                """, Boolean.class)).containsExactly(true, true);
    }

    @Test
    void eachUsageTypeHasItsOwnPrice() {
        price(UsageType.DATA, "0.02", "2026-12-01");

        assertThat(charge("data", UsageType.DATA, UsageUnit.MB, MIDNIGHT)).isEqualByComparingTo("1.20");
        assertThat(call("voice", MIDNIGHT)).isEqualByComparingTo("6.00");
    }

    @Test
    void theNewestEntryWinsForTheSameStartDateButNotOverALaterOne() {
        price(UsageType.VOICE, "0.50", "2026-12-16");
        price(UsageType.VOICE, "0.12", "2026-12-16");   // the typing mistake above, put right
        price(UsageType.VOICE, "0.30", "2026-12-14");   // entered last, but starts earlier

        assertThat(call("fixed-entry", MIDNIGHT)).isEqualByComparingTo("7.20");
        assertThat(call("earlier-entry", BEFORE_MIDNIGHT)).isEqualByComparingTo("18.00");
    }

    @Test
    void usageWithoutAPriceIsRejectedAndNotChargedAsFree() {
        jdbc.update("UPDATE usage_rate SET effective_from = '2026-12-16' WHERE usage_type = 'SMS'");
        try {
            assertThatThrownBy(() -> charge("no-price", UsageType.SMS, UsageUnit.COUNT, BEFORE_MIDNIGHT))
                    .isInstanceOf(InvalidUsageEventException.class)
                    .hasMessage("No SMS price on charge plan 1 for 2026-12-15");
        } finally {
            jdbc.update("UPDATE usage_rate SET effective_from = '2000-01-01' WHERE usage_type = 'SMS'");
        }
        // Once the price exists, the same event can be charged.
        assertThat(charge("no-price", UsageType.SMS, UsageUnit.COUNT, BEFORE_MIDNIGHT)).isEqualByComparingTo("6.00");
    }

    @Test
    void theUpgradeMovesTheOldPriceAndLinksOldUsageToIt() throws Exception {
        String upgrade = Files.readString(Path.of("docs/demo/slice5-upgrade.sql"));
        jdbc.execute("CREATE TABLE seed_prices AS SELECT * FROM usage_rate");
        try {
            jdbc.update("DELETE FROM usage_rate");
            jdbc.update("UPDATE mediated_usage SET usage_rate_id = NULL");
            jdbc.execute("ALTER TABLE charge_plan ADD COLUMN rate_per_unit numeric(19,6)");
            jdbc.update("UPDATE charge_plan SET rate_per_unit = 0.1");
            jdbc.update("UPDATE mediated_usage SET rate_per_unit = 0.3 WHERE source_event_id = 'call-2'");

            jdbc.execute(upgrade);
            jdbc.execute(upgrade);

            assertThat(jdbc.queryForList("SELECT usage_type || ' ' || rate_per_unit FROM usage_rate ORDER BY id", String.class))
                    .containsExactlyInAnyOrder("VOICE 0.100000", "DATA 0.100000", "SMS 0.100000");
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.columns
                    WHERE table_name = 'charge_plan' AND column_name = 'rate_per_unit'""", Long.class)).isZero();
            List<String> notLinked = jdbc.queryForList(
                    "SELECT source_event_id FROM mediated_usage WHERE usage_rate_id IS NULL", String.class);
            // Other tests here leave usage at their own prices, which is not linked either.
            assertThat(notLinked).contains("call-2").doesNotContain("call-1", "call-zero", "late");
        } finally {
            jdbc.update("UPDATE mediated_usage SET rate_per_unit = 0.1 WHERE source_event_id = 'call-2'");
            jdbc.execute("ALTER TABLE charge_plan DROP COLUMN IF EXISTS rate_per_unit");
            jdbc.update("DELETE FROM usage_rate");
            jdbc.execute("INSERT INTO usage_rate SELECT * FROM seed_prices");
            jdbc.execute("DROP TABLE seed_prices");
        }
    }
}
