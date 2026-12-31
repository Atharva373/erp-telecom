package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.usage.ReRatePreview;
import com.atharva.erp_telecom.usage.ReRateResult;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageOutcome;
import com.atharva.erp_telecom.usage.UsageReRateService;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * Slice 5 step 5: a price entered late reaches the uninvoiced charges in one go. Today is 5 January 2027. Every
 * test starts with the seed's books and only its prices of 0.10.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "photon.dev.endpoints.enabled=true")
@Sql(scripts = {"/usage-slice1-seed.sql", "/billing-seed.sql"}, executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class UsageReRateIntegrationTest extends ReconciliationTestBase {

    private static final LocalDate TODAY = LocalDate.parse("2027-01-05");

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired UsageReRateService service;
    @Autowired MediationService mediation;
    @Autowired UsageCorrectionService corrections;
    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;

    private void price(UsageType type, String rate, String from) {
        jdbc.update("""
                INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on)
                VALUES (1, ?, ?, CAST(? AS date), 'Test', 'test', NOW())
                """, type.name(), new BigDecimal(rate), from);
    }

    private static UsageEvent data(String eventId, String mb, String usedAt) {
        return new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "SUB-1001", UsageType.DATA, new BigDecimal(mb),
                UsageUnit.MB, Instant.parse(usedAt));
    }

    private void use(String eventId, String mb, String usedAt) {
        assertThat(pipeline.handle(data(eventId, mb, usedAt))).isEqualTo(UsageOutcome.POSTED);
    }

    private List<String> versions(String eventId) {
        return jdbc.queryForList("SELECT version || ' ' || status || ' ' || amount FROM mediated_usage "
                + "WHERE source_event_id = ? ORDER BY version", String.class, eventId);
    }

    private ReRateResult run(String from, int expected) {
        return service.run(1L, UsageType.DATA, LocalDate.parse(from), expected, "Price entered late", "asha");
    }

    private ReRatePreview preview(String from) {
        return service.preview(1L, UsageType.DATA, LocalDate.parse(from));
    }

    /** Without C6: rows arrive at the real time of the test run, so it cannot know they missed the bill run. */
    private List<Finding> findings() {
        ReconciliationScope scope = ReconciliationScope.of(TODAY, Instant.now(), ledgerZone);
        List<Finding> all = new ArrayList<>(recordChecks.run(scope));
        all.addAll(balanceCheck.run(scope));
        all.removeIf(f -> f.check() == CheckCode.C6_POSTED_NOT_BILLED);
        return all;
    }

    /** Takes back what the test charged, the normal way, so the next one starts with the seed's books and prices. */
    @AfterEach
    void onlyTheSeedIsLeft() {
        for (Map<String, Object> row : jdbc.queryForList("SELECT source_event_id AS id, version FROM mediated_usage "
                + "WHERE status <> 'REVERSED' AND source_event_id NOT IN ('call-1', 'call-2', 'call-zero', 'late')")) {
            corrections.cancel("SW1", (String) row.get("id"), (Integer) row.get("version"), "End of test", "test");
        }
        jdbc.update("DELETE FROM usage_rate WHERE created_by <> 'seed'");
        assertThat(findings()).isEmpty();
    }

    @Test
    void everyChargeGetsThePriceOfItsOwnDayAndTheBooksAgree() {
        use("before", "100", "2026-12-14T18:29:59Z");   // 14 Dec in India, one second before the new price
        use("first", "100", "2026-12-14T18:30:00Z");
        use("later", "100", "2026-12-18T10:00:00Z");
        price(UsageType.DATA, "0.50", "2026-12-15");
        price(UsageType.DATA, "0.12", "2026-12-15");    // replaces the typing mistake above
        price(UsageType.DATA, "0.08", "2026-12-17");
        assertThat(findings()).extracting(Finding::check).containsExactly(CheckCode.C2_RATING, CheckCode.C2_RATING);

        ReRatePreview preview = preview("2026-12-01");
        assertThat(preview).isEqualTo(new ReRatePreview(2, new BigDecimal("20.00"), new BigDecimal("20.00"),
                new BigDecimal("0.00"), 0, 0, List.of()));
        assertThat(preview("2026-12-17").difference()).isEqualByComparingTo("-2.00");
        assertThat(versions("first")).containsExactly("1 POSTED 10.00");   // a preview changes nothing

        assertThat(run("2026-12-01", 2)).isEqualTo(new ReRateResult(2, new BigDecimal("0.00"), 0, 0, List.of()));
        assertThat(versions("before")).containsExactly("1 POSTED 10.00");
        assertThat(versions("first")).containsExactly("1 REVERSED 10.00", "2 POSTED 12.00");
        assertThat(versions("later")).containsExactly("1 REVERSED 10.00", "2 POSTED 8.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM usage_correction WHERE reason = 'Price entered late' "
                + "AND corrected_by = 'asha'", Long.class)).isEqualTo(2);
        assertThat(findings()).isEmpty();
        assertThat(preview("2026-12-01").charges()).isZero();
    }

    @Test
    void invoicedChargesAreListedButNotTouched() {
        price(UsageType.VOICE, "0.12", "2026-12-10");
        ReRatePreview preview = service.preview(1L, UsageType.VOICE, LocalDate.parse("2026-12-01"));
        assertThat(preview.charges()).isZero();
        assertThat(preview.invoicedTotal()).isEqualTo(2);
        assertThat(preview.invoiced()).containsExactly(
                new ReRatePreview.Invoiced("SW1", "call-1", 1, new BigDecimal("12.50"), new BigDecimal("15.00")),
                new ReRatePreview.Invoiced("SW1", "call-2", 1, new BigDecimal("6.00"), new BigDecimal("7.20")));
    }

    @Test
    void anOutdatedPreviewChangesNothing() {
        use("seen", "100", "2026-12-15T10:00:00Z");
        use("unseen", "100", "2026-12-15T10:00:00Z");
        price(UsageType.DATA, "0.12", "2026-12-15");
        assertThatThrownBy(() -> run("2026-12-15", 1)).isInstanceOf(RepairRefusedException.class)
                .hasMessage("The preview is out of date: 2 charge(s) to correct now, not 1");
        assertThat(versions("seen")).containsExactly("1 POSTED 10.00");
    }

    @Test
    void aChargeThatIsInvoicedInTheMeantimeGetsNoCreditNote() {
        use("race", "100", "2026-12-15T10:00:00Z");
        price(UsageType.DATA, "0.12", "2026-12-15");
        CompletableFuture<ReRateResult> run = tx.execute(t -> {
            jdbc.update("UPDATE mediated_usage SET status = 'BILLED' WHERE source_event_id = 'race'");
            CompletableFuture<ReRateResult> waiting = CompletableFuture.supplyAsync(() -> run("2026-12-15", 1));
            assertThatThrownBy(() -> waiting.get(1, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            return waiting;
        });
        assertThat(run.join().corrected()).isZero();
        assertThat(run.join().failures()).singleElement()
                .satisfies(f -> assertThat(f.reason()).endsWith("is on an invoice by now"));
        assertThat(versions("race")).containsExactly("1 BILLED 10.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM credit_note", Long.class)).isZero();
        jdbc.update("UPDATE mediated_usage SET status = 'POSTED' WHERE source_event_id = 'race'");
    }

    @Test
    void oneChargeThatCannotBeCorrectedDoesNotStopTheOthers() {
        use("too-exact", "100.0000001", "2026-12-15T10:00:00Z");   // stored with 6 decimals
        use("normal", "100", "2026-12-15T10:00:00Z");
        price(UsageType.DATA, "0.12", "2026-12-15");

        ReRateResult result = run("2026-12-15", 2);
        assertThat(result.corrected()).isEqualTo(1);
        assertThat(result.difference()).isEqualByComparingTo("2.00");
        assertThat(result.failed()).isEqualTo(1);
        assertThat(result.failures()).singleElement().satisfies(f -> {
            assertThat(f.eventId()).isEqualTo("too-exact");
            assertThat(f.reason()).contains("more decimals than were stored");
        });
        assertThat(versions("too-exact")).containsExactly("1 POSTED 10.00");
        assertThat(versions("normal")).containsExactly("1 REVERSED 10.00", "2 POSTED 12.00");
    }

    @Test
    void usageThatIsNotInTheLedgerYetWaits() {
        UsageEvent stuck = data("stuck", "100", "2026-12-15T10:00:00Z");
        mediation.mediateAndRate(stuck);
        price(UsageType.DATA, "0.12", "2026-12-15");
        assertThat(preview("2026-12-15")).extracting(ReRatePreview::charges, ReRatePreview::notPosted).containsExactly(0, 1);

        pipeline.handle(stuck);
        assertThat(preview("2026-12-15")).extracting(ReRatePreview::charges, ReRatePreview::notPosted).containsExactly(1, 0);
    }

    @Test
    void moreChargesThanOnePageAreAllCorrected() {
        for (int i = 0; i < 501; i++) {
            use("many-" + i, "100", "2026-12-15T10:00:00Z");
        }
        price(UsageType.DATA, "0.12", "2026-12-15");
        ReRateResult result = run("2026-12-15", 501);
        assertThat(result.corrected()).isEqualTo(501);
        assertThat(result.difference()).isEqualByComparingTo("1002.00");
        assertThat(preview("2026-12-15").charges()).isZero();
    }

    @Test
    @WithMockUser(username = "asha", roles = "ADMIN")
    void theEndpointsPreviewAndRun() throws Exception {
        use("rest", "100", "2026-12-15T10:00:00Z");
        price(UsageType.DATA, "0.12", "2026-12-15");
        String path = "/dev/usage/re-rates";
        mvc.perform(get(path).param("chargePlanId", "1").param("usageType", "DATA").param("from", "2026-12-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.charges").value(1)).andExpect(jsonPath("$.difference").value(2.0));
        mvc.perform(get(path).param("chargePlanId", "99").param("usageType", "DATA").param("from", "2026-12-15"))
                .andExpect(status().isNotFound());

        String body = "{\"chargePlanId\":1,\"usageType\":\"DATA\",\"from\":\"2026-12-15\",\"reason\":\"Late price\"%s}";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body.formatted("")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.expectedCharges").exists());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body.formatted(",\"expectedCharges\":5")))
                .andExpect(status().isConflict());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body.formatted(",\"expectedCharges\":1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.corrected").value(1))
                .andExpect(jsonPath("$.difference").value(2.0));
    }

    @Test
    @WithMockUser(roles = "USER")
    void theEndpointsNeedTheAdminRole() throws Exception {
        mvc.perform(get("/dev/usage/re-rates").param("chargePlanId", "1").param("usageType", "DATA").param("from", "2026-12-15"))
                .andExpect(status().isForbidden());
    }
}
