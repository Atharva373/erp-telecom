package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.mediation.MediationStatus;
import com.atharva.erp_telecom.usage.CorrectionResult;
import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageOutcome;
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
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice 4 step 6: a wrong charge that is not invoiced yet is reversed and charged again. The usage is from
 * 10 December 2026, today is 5 January 2027 and both periods are open. Every test ends with the full
 * reconciliation finding nothing, for December and for today.
 */
@AutoConfigureMockMvc
@Sql(scripts = {"/usage-slice1-seed.sql", "/billing-seed.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class UsageCorrectionIntegrationTest extends ReconciliationTestBase {

    private static final LocalDate TODAY = LocalDate.parse("2027-01-05");
    private static final Instant USED_ON = Instant.parse("2026-12-10T10:15:30Z");

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired UsageCorrectionService service;
    @Autowired UsageRetryService retries;
    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;

    @AfterEach
    void theBooksStillAgree() {
        assertThat(findings(YEAR_END)).isEmpty();
        assertThat(findings(TODAY)).isEmpty();
    }

    private List<Finding> findings(LocalDate asOf) {
        ReconciliationScope scope = ReconciliationScope.of(asOf, Instant.now(), ledgerZone);
        List<Finding> all = new ArrayList<>(recordChecks.run(scope));
        all.addAll(balanceCheck.run(scope));
        // The rows arrive at the real time of the test run, not on the test's 5 January, so C6 cannot know that
        // they missed the December bill run.
        all.removeIf(f -> f.check() == CheckCode.C6_POSTED_NOT_BILLED);
        return all;
    }

    private void charge(String eventId, String seconds) {
        assertThat(send(eventId, UsageType.VOICE, seconds, UsageUnit.SECONDS)).isEqualTo(UsageOutcome.POSTED);
    }

    private static UsageEvent call(String eventId, String subscriber, String seconds) {
        return new UsageEvent(1, eventId, "SW1", "PHOTON_MH", subscriber, UsageType.VOICE,
                new BigDecimal(seconds), UsageUnit.SECONDS, USED_ON);
    }

    private CorrectionResult correct(String eventId, int version, String seconds) {
        return service.correct(call(eventId, "SUB-1001", seconds), version, "Switch sent a wrong duration", "asha");
    }

    /** One line per version: number, status, amount. */
    private List<String> versions(String eventId) {
        return jdbc.queryForList("SELECT version || ' ' || status || ' ' || amount FROM mediated_usage "
                + "WHERE source_event_id = ? ORDER BY version", String.class, eventId);
    }

    /** What the event adds to 1150 after everything posted for it. */
    private BigDecimal unbilled(String eventId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN l.entry_type = 'DEBIT' THEN l.amount ELSE -l.amount END), 0)
                FROM journal_entry_lines l JOIN journal_entries j ON j.id = l.journal_entry_id
                WHERE l.account_code = '1150' AND j.source_transaction_id = ?
                """, BigDecimal.class, "SW1:" + eventId);
    }

    private long journals(String eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE source_transaction_id = ?", Long.class, "SW1:" + eventId);
    }

    @Test
    void aCorrectionReversesTheOldChargeAndPostsTheRightOneToday() {
        charge("wrong", "1250");
        CorrectionResult result = correct("wrong", 1, "125");

        assertThat(result).isEqualTo(new CorrectionResult("SW1", "wrong", 2, MediationStatus.POSTED,
                new BigDecimal("125.00"), new BigDecimal("12.50"), null, null));
        assertThat(versions("wrong")).containsExactly("1 REVERSED 125.00", "2 POSTED 12.50");
        assertThat(unbilled("wrong")).isEqualByComparingTo("12.50");
        assertThat(jdbc.queryForList("SELECT DISTINCT posting_date::date::text FROM journal_entries "
                + "WHERE source_transaction_id = 'SW1:wrong' AND id > (SELECT journal_entry_id FROM mediated_usage "
                + "WHERE source_event_id = 'wrong' AND version = 1)", String.class)).containsExactly("2027-01-05");
        assertThat(jdbc.queryForMap("SELECT reason, corrected_by FROM usage_correction WHERE old_usage_id = "
                + "(SELECT id FROM mediated_usage WHERE source_event_id = 'wrong' AND version = 1)"))
                .containsEntry("corrected_by", "asha").containsEntry("reason", "Switch sent a wrong duration");
    }

    @Test
    void aVersionCanBeCorrectedAgainButOnlyTheNewestOne() {
        charge("twice", "100");
        correct("twice", 1, "200");
        assertThatThrownBy(() -> correct("twice", 1, "300")).isInstanceOf(RepairRefusedException.class)
                .hasMessageContaining("already corrected");
        assertThatThrownBy(() -> correct("twice", 2, "200")).isInstanceOf(RepairRefusedException.class)
                .hasMessageContaining("already has this content and price");
        assertThatThrownBy(() -> correct("twice", 3, "300")).isInstanceOf(ResourceNotFoundException.class);

        correct("twice", 2, "100");   // back to the first content
        assertThat(versions("twice")).containsExactly("1 REVERSED 10.00", "2 REVERSED 20.00", "3 POSTED 10.00");
        assertThat(unbilled("twice")).isEqualByComparingTo("10.00");
    }

    @Test
    void eightClicksAtOnceCorrectOnce() {
        charge("clicks", "100");
        List<CompletableFuture<String>> clicks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            clicks.add(CompletableFuture.supplyAsync(() -> {
                try {
                    correct("clicks", 1, "50");
                    return "corrected";
                } catch (RepairRefusedException e) {
                    return "refused";
                }
            }));
        }
        assertThat(clicks.stream().map(CompletableFuture::join)).containsOnlyOnce("corrected").hasSize(8)
                .containsOnly("corrected", "refused");
        assertThat(versions("clicks")).containsExactly("1 REVERSED 10.00", "2 POSTED 5.00");
        assertThat(journals("clicks")).isEqualTo(3);
    }

    @Test
    void aCorrectionDuringTheBillRunLeavesEachUsageChargedOnceWithTheRightAmount() {
        LocalDate january = LocalDate.parse("2027-01-31");
        for (int i = 0; i < 20; i++) {
            charge("race-" + i, "100");
        }
        CompletableFuture<Void> bill = CompletableFuture.runAsync(() -> billRun.run(january));
        int corrected = 0;
        for (int i = 0; i < 20; i++) {
            try {
                correct("race-" + i, 1, "50");
                corrected++;
            } catch (RepairRefusedException e) {
                assertThat(e).hasMessageContaining("not in the ledger yet");   // billed a moment ago
            }
        }
        bill.join();
        // A run that lost against a correction bills nothing for the account; the next run picks it up.
        assertThat(billRun.run(january).failed()).isZero();

        // Corrected before the run took it: billed at 5. Corrected after: credited, and 5 waits for the next run.
        assertThat(jdbc.queryForList("SELECT amount FROM mediated_usage WHERE source_event_id LIKE 'race-%' "
                + "AND status IN ('BILLED', 'POSTED')", BigDecimal.class)).hasSize(20)
                .filteredOn(amount -> amount.compareTo(new BigDecimal("5")) == 0).hasSize(corrected);
        assertThat(findings(january)).isEmpty();
    }

    @Test
    void aCorrectionWaitsForABillRunThatHasTheUsageAndIsThenRefused() {
        charge("locked", "100");
        CompletableFuture<CorrectionResult> correction = tx.execute(t -> {
            jdbc.update("UPDATE mediated_usage SET status = 'BILLED' WHERE source_event_id = 'locked'");
            CompletableFuture<CorrectionResult> waiting = CompletableFuture.supplyAsync(() -> correct("locked", 1, "50"));
            assertThatThrownBy(() -> waiting.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            return waiting;
        });
        assertThatThrownBy(correction::join).hasRootCauseInstanceOf(RepairRefusedException.class);
        assertThat(versions("locked")).containsExactly("1 BILLED 10.00");
        jdbc.update("UPDATE mediated_usage SET status = 'POSTED' WHERE source_event_id = 'locked'");
    }

    @Test
    void aCancelledChargeIsGoneAndNeverComesBack() {
        charge("ghost", "100");
        CorrectionResult result = service.cancel("SW1", "ghost", 1, "Test call by the network team", "asha");
        assertThat(result.newAmount()).isEqualByComparingTo("0");
        assertThat(versions("ghost")).containsExactly("1 REVERSED 10.00");
        assertThat(unbilled("ghost")).isEqualByComparingTo("0");

        assertThat(send("ghost", UsageType.VOICE, "100", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.DUPLICATE);
        assertThat(journals("ghost")).isEqualTo(2);
        assertThatThrownBy(() -> service.cancel("SW1", "ghost", 1, "again", "ravi")).isInstanceOf(RepairRefusedException.class);
    }

    @Test
    void aCorrectionAnswersTheConflictThatAskedForItAndAnOldResendOpensNone() {
        charge("resent", "100");
        send("resent", UsageType.VOICE, "150", UsageUnit.SECONDS);
        correct("resent", 1, "150");
        assertThat(jdbc.queryForObject("SELECT status || ' ' || decided_by FROM usage_conflict WHERE source_event_id = 'resent'",
                String.class)).isEqualTo("ACCEPTED asha");

        assertThat(send("resent", UsageType.VOICE, "100", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.DUPLICATE);
        assertThat(send("resent", UsageType.VOICE, "150", UsageUnit.SECONDS)).isEqualTo(UsageOutcome.DUPLICATE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM usage_conflict WHERE source_event_id = 'resent'", Long.class)).isEqualTo(1);
    }

    // The prices these two tests add start after the 10th, so they leave the other tests' usage alone.
    private void price(UsageType type, String rate, String from) {
        jdbc.update("""
                INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on)
                VALUES (1, ?, ?, CAST(? AS date), 'Test', 'test', NOW())
                """, type.name(), new BigDecimal(rate), from);
    }

    private static UsageEvent usage(String eventId, UsageType type, String quantity, UsageUnit unit, String day) {
        return new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "SUB-1001", type, new BigDecimal(quantity), unit,
                Instant.parse(day + "T10:15:30Z"));
    }

    @Test
    void aCorrectionIsPricedForItsOwnUsageDateAndType() {
        charge("rate", "100");
        charge("moved", "100");
        price(UsageType.VOICE, "0.20", "2026-12-20");
        price(UsageType.DATA, "0.03", "2026-12-20");

        // Today's price is 0.20, but the call was on the 10th.
        assertThat(correct("rate", 1, "50").newAmount()).isEqualByComparingTo("5.00");
        assertThat(service.correct(usage("rate", UsageType.VOICE, "50", UsageUnit.SECONDS, "2026-12-20"), 2, "Wrong day", "asha")
                .newAmount()).isEqualByComparingTo("10.00");
        assertThat(service.correct(usage("rate", UsageType.DATA, "50", UsageUnit.MB, "2026-12-20"), 3, "Was data", "asha")
                .newAmount()).isEqualByComparingTo("1.50");

        service.correct(call("moved", "SUB-2001", "100"), 1, "Wrong subscriber", "asha");
        assertThat(jdbc.queryForList("SELECT finance_profile_id FROM mediated_usage WHERE source_event_id = 'moved' ORDER BY version",
                Long.class)).containsExactly(11L, 12L);
    }

    @Test
    void aPriceEnteredLateIsReportedUntilTheSameContentIsCorrected() {
        UsageEvent sms = usage("late-price", UsageType.SMS, "100", UsageUnit.COUNT, "2026-12-15");
        assertThat(pipeline.handle(sms)).isEqualTo(UsageOutcome.POSTED);
        assertThatThrownBy(() -> service.correct(sms, 1, "Nothing changed", "asha"))
                .isInstanceOf(RepairRefusedException.class).hasMessageContaining("already has this content and price");
        assertThat(versions("late-price")).containsExactly("1 POSTED 10.00");

        price(UsageType.SMS, "0.15", "2026-12-15");
        assertThat(findings(TODAY)).singleElement().satisfies(f -> {
            assertThat(f.check()).isEqualTo(CheckCode.C2_RATING);
            assertThat(f.message()).isEqualTo("Charged at 0.100000 but the SMS price for 2026-12-15 is 0.150000");
            assertThat(f.expected()).isEqualByComparingTo("15.00");
            assertThat(f.actual()).isEqualByComparingTo("10.00");
        });

        assertThat(service.correct(sms, 1, "Price entered late", "asha").newAmount()).isEqualByComparingTo("15.00");
        assertThatThrownBy(() -> service.correct(sms, 2, "Again", "asha")).isInstanceOf(RepairRefusedException.class);
        assertThat(versions("late-price")).containsExactly("1 REVERSED 10.00", "2 POSTED 15.00");
    }

    @Test
    void freeUsageCanBecomeChargedAndTheOtherWayRound() {
        assertThat(send("free", UsageType.SMS, "0.01", UsageUnit.COUNT)).isEqualTo(UsageOutcome.ZERO_RATED);
        correct("free", 1, "100");
        assertThat(service.correct(new UsageEvent(1, "free", "SW1", "PHOTON_MH", "SUB-1001", UsageType.SMS,
                new BigDecimal("0.01"), UsageUnit.COUNT, USED_ON), 2, "It was free", "asha").status())
                .isEqualTo(MediationStatus.ZERO_RATED);
        assertThat(versions("free")).containsExactly("1 REVERSED 0.00", "2 REVERSED 10.00", "3 ZERO_RATED 0.00");
        assertThat(unbilled("free")).isEqualByComparingTo("0");
    }

    @Test
    void nothingChangesWhenTheCorrectionIsRefused() {
        charge("refused", "100");
        assertThatThrownBy(() -> service.correct(call("refused", "SUB-UNKNOWN", "50"), 1, "x", "asha"))
                .isInstanceOf(InvalidUsageEventException.class);
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE fiscal_year = 2027");
        try {
            assertThatThrownBy(() -> correct("refused", 1, "50")).isInstanceOf(RepairRefusedException.class)
                    .hasMessageContaining("Nothing can be posted today");
        } finally {
            jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE fiscal_year = 2027");
        }
        assertThat(versions("refused")).containsExactly("1 POSTED 10.00");
        assertThat(journals("refused")).isEqualTo(1);
    }

    @Test
    void aCrashBeforeTheNewChargeIsPostedIsRepairedByTheRetry() {
        charge("crash", "100");
        jdbc.update("UPDATE posting_rules SET active = false WHERE id = 1");
        CorrectionResult result;
        try {
            result = correct("crash", 1, "50");
        } finally {
            jdbc.update("UPDATE posting_rules SET active = true WHERE id = 1");
        }
        assertThat(result.status()).isEqualTo(MediationStatus.RATED);
        assertThat(result.postingProblem()).isNotBlank();
        assertThat(unbilled("crash")).isEqualByComparingTo("0");
        assertThat(findings(TODAY)).isEmpty();
        assertThatThrownBy(() -> correct("crash", 2, "60")).isInstanceOf(RepairRefusedException.class)
                .hasMessageContaining("retry stuck usage");

        jdbc.update("UPDATE mediated_usage SET created_on = created_on - INTERVAL '1 hour' WHERE source_event_id = 'crash' AND version = 2");
        assertThat(findings(TODAY)).singleElement().satisfies(f -> {
            assertThat(f.check()).isEqualTo(CheckCode.C4_RATED_NOT_POSTED);
            assertThat(f.recordRef()).isEqualTo("usage:SW1:crash:v2");
        });
        assertThat(retries.retryStuck().posted()).isEqualTo(1);
        assertThat(versions("crash")).containsExactly("1 REVERSED 10.00", "2 POSTED 5.00");
        assertThat(unbilled("crash")).isEqualByComparingTo("5.00");
    }

    @Test
    void c5NoticesAReversedChargeWhoseJournalWasNotReversed() {
        charge("half", "100");
        jdbc.update("UPDATE mediated_usage SET status = 'REVERSED', reversed_on = '2027-01-05' WHERE source_event_id = 'half'");
        assertThat(findings(TODAY)).extracting(Finding::check)
                .containsExactly(CheckCode.C5_USAGE_JOURNAL, CheckCode.C9_UNBILLED_BALANCE);
        jdbc.update("UPDATE mediated_usage SET status = 'POSTED', reversed_on = NULL WHERE source_event_id = 'half'");
    }

    @Test
    @WithMockUser(username = "asha", roles = "ADMIN")
    void theEndpointsCorrectCancelAndShowTheHistory() throws Exception {
        charge("rest", "1000");
        String correct = """
                {"sourceSystem":"SW1","eventId":"rest","version":1,"reason":"Wrong duration",
                 "corrected":{"companyCode":"PHOTON_MH","subscriberId":"SUB-1001","usageType":"VOICE",
                              "quantity":%s,"unit":"SECONDS","occurredAt":"2026-12-10T10:15:30Z"}}
                """;
        String path = "/dev/usage/corrections";
        mvc.perform(json(path, "{\"sourceSystem\":\"SW1\",\"eventId\":\"rest\",\"version\":1,\"reason\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(json(path, correct.formatted("-5"))).andExpect(status().isBadRequest());
        mvc.perform(json(path, correct.formatted("100"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.newAmount").value(10.0));
        mvc.perform(json(path, correct.formatted("100"))).andExpect(status().isConflict());
        mvc.perform(json(path + "/cancel", "{\"sourceSystem\":\"SW1\",\"eventId\":\"rest\",\"version\":2,\"reason\":\"Never happened\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(path).param("sourceSystem", "SW1").param("eventId", "rest")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].reason").value("Wrong duration"))
                .andExpect(jsonPath("$[1].status").value("REVERSED"))
                .andExpect(jsonPath("$[1].reversedBy").value("asha"));
        mvc.perform(get(path).param("sourceSystem", "SW1").param("eventId", "nope")).andExpect(status().isNotFound());
    }

    private static MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    @WithMockUser(roles = "USER")
    void theEndpointsNeedTheAdminRole() throws Exception {
        mvc.perform(get("/dev/usage/corrections").param("sourceSystem", "SW1").param("eventId", "call-1"))
                .andExpect(status().isForbidden());
    }
}
