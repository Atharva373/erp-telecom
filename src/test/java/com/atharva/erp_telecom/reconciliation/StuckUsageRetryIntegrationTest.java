package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.usage.UsageRetryResult;
import com.atharva.erp_telecom.usage.UsageRetryService;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 4 step 3: usage left in RATED is posted by the retry. It is 5 January 2027; January has no period yet. */
@AutoConfigureMockMvc
class StuckUsageRetryIntegrationTest extends ReconciliationTestBase {

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired UsageRetryService retry;
    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;
    @Autowired MockMvc mvc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM mediated_usage WHERE status = 'RATED'");
        jdbc.update("DELETE FROM posting_periods WHERE id = 2");
        jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 1");
    }

    private void closeDecember() {
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = 1");
    }

    private void openJanuary() {
        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW())
                """);
    }

    private void stick(String eventId) {
        assertThatThrownBy(() -> send(eventId, UsageType.VOICE, "100", UsageUnit.SECONDS))
                .isInstanceOf(IllegalPostingRuleException.class);
        assertThat(statusOf(eventId)).isEqualTo("RATED");
    }

    private void age(String eventId) {
        jdbc.update("UPDATE mediated_usage SET created_on = created_on - INTERVAL '16 minutes' WHERE source_event_id = ?", eventId);
    }

    private String statusOf(String eventId) {
        return jdbc.queryForObject("SELECT status FROM mediated_usage WHERE source_event_id = ?", String.class, eventId);
    }

    private long journalsOf(String eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE source_transaction_id = ?", Long.class, "SW1:" + eventId);
    }

    private List<String> stuckFindings() {
        ReconciliationScope scope = ReconciliationScope.of(LocalDate.parse("2027-01-31"), Instant.now(), ledgerZone);
        assertThat(balanceCheck.run(scope)).isEmpty();
        return recordChecks.run(scope).stream()
                .filter(f -> f.check() == CheckCode.C4_RATED_NOT_POSTED).map(Finding::recordRef).toList();
    }

    @Test
    void stuckUsageIsPostedOnceAPeriodIsOpen() {
        closeDecember();
        stick("stuck-1");
        stick("stuck-2");
        assertThat(retry.retryStuck().found()).isZero();   // seconds old: may still be in progress

        age("stuck-1");
        age("stuck-2");
        UsageRetryResult tooEarly = retry.retryStuck();
        assertThat(tooEarly.failed()).isEqualTo(2);
        assertThat(tooEarly.failures()).extracting(UsageRetryResult.Failure::eventId).containsExactly("stuck-1", "stuck-2");
        assertThat(stuckFindings()).containsExactly("usage:SW1:stuck-1", "usage:SW1:stuck-2");

        openJanuary();
        assertThat(retry.retryStuck()).isEqualTo(new UsageRetryResult(2, 2, 0, 0, List.of()));
        assertThat(statusOf("stuck-1")).isEqualTo("POSTED");
        assertThat(stuckFindings()).isEmpty();

        assertThat(retry.retryStuck().found()).isZero();
        assertThat(journalsOf("stuck-1")).isEqualTo(1);
    }

    @Test
    void aJournalThatAlreadyExistsIsNotPostedTwice() {
        // The app stopped after the journal was saved and before the row was marked.
        send("crashed", UsageType.VOICE, "100", UsageUnit.SECONDS);
        jdbc.update("UPDATE mediated_usage SET status = 'RATED', journal_entry_id = NULL, posting_date = NULL WHERE source_event_id = 'crashed'");
        age("crashed");

        assertThat(retry.retryStuck()).isEqualTo(new UsageRetryResult(1, 0, 1, 0, List.of()));
        assertThat(statusOf("crashed")).isEqualTo("POSTED");
        assertThat(journalsOf("crashed")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT m.posting_date = j.posting_date FROM mediated_usage m "
                + "JOIN journal_entries j ON j.id = m.journal_entry_id WHERE m.source_event_id = 'crashed'", Boolean.class)).isTrue();
    }

    @Test
    void oneRowThatCannotBePostedDoesNotStopTheOthers() {
        closeDecember();
        stick("no-period");
        stick("fine");
        age("no-period");
        age("fine");
        jdbc.update("UPDATE mediated_usage SET occurred_at = '2026-11-10T10:15:30Z' WHERE source_event_id = 'no-period'");
        openJanuary();

        UsageRetryResult result = retry.retryStuck();
        assertThat(result.posted()).isEqualTo(1);
        assertThat(result.failures()).singleElement().satisfies(f -> {
            assertThat(f.eventId()).isEqualTo("no-period");
            assertThat(f.reason()).contains("not configured");
        });
        assertThat(statusOf("fine")).isEqualTo("POSTED");
        assertThat(statusOf("no-period")).isEqualTo("RATED");
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void theEndpointReturnsTheResult() throws Exception {
        closeDecember();
        stick("via-rest");
        age("via-rest");
        openJanuary();
        mvc.perform(post("/dev/usage/retries")).andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(1)).andExpect(jsonPath("$.posted").value(1));
    }

    @Test
    @WithMockUser(roles = "USER")
    void theEndpointNeedsTheAdminRole() throws Exception {
        mvc.perform(post("/dev/usage/retries")).andExpect(status().isForbidden());
    }
}
