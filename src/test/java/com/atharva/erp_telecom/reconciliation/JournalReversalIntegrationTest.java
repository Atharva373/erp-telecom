package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.accounting.service.JournalEntryService;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Slice 4 step 6: a reversal follows the same period rules as any journal. It is 5 January 2027. */
class JournalReversalIntegrationTest extends ReconciliationTestBase {

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired JournalEntryService journals;

    private Long journalOf(String eventId) {
        return jdbc.queryForObject("SELECT journal_entry_id FROM mediated_usage WHERE source_event_id = ?", Long.class, eventId);
    }

    @Test
    void aReversalNeedsAnOpenPeriodTodayAndIsFullyRecorded() {
        send("to-reverse", UsageType.VOICE, "100", UsageUnit.SECONDS);
        Long journal = journalOf("to-reverse");

        assertThatThrownBy(() -> journals.reverse(journal, "asha")).isInstanceOf(IllegalPostingRuleException.class);
        assertThat(jdbc.queryForObject("SELECT reversed FROM journal_entries WHERE id = ?", Boolean.class, journal)).isFalse();

        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW())
                """);
        journals.reverse(journal, "asha");
        Map<String, Object> reversal = jdbc.queryForMap("SELECT * FROM journal_entries WHERE reversal_of = ?", journal);
        assertThat(reversal.get("posting_date")).isEqualTo(Timestamp.valueOf("2027-01-05 10:00:00"));
        assertThat(reversal.get("fiscal_year")).isEqualTo(2027);
        assertThat(reversal.get("posting_period")).isEqualTo(1);
        assertThat(reversal.get("created_by")).isEqualTo("asha");
        assertThat(reversal.get("finance_profile_id")).isEqualTo("11");
        jdbc.update("DELETE FROM posting_periods WHERE id = 2");
    }

    @Test
    void postingUnderTheKeyOfAReversedJournalIsNotReportedAsDone() {
        send("reversed-key", UsageType.VOICE, "100", UsageUnit.SECONDS);
        jdbc.update("UPDATE journal_entries SET reversed = true WHERE id = ?", journalOf("reversed-key"));
        jdbc.update("UPDATE mediated_usage SET status = 'RATED', journal_entry_id = NULL WHERE source_event_id = 'reversed-key'");

        assertThatThrownBy(() -> send("reversed-key", UsageType.VOICE, "100", UsageUnit.SECONDS))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("reversed");
        assertThat(jdbc.queryForObject("SELECT status FROM mediated_usage WHERE source_event_id = 'reversed-key'", String.class))
                .isEqualTo("RATED");
    }
}
