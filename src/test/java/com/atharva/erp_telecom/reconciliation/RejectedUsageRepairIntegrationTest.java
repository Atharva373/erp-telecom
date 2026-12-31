package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.mediation.MediationStatus;
import com.atharva.erp_telecom.usage.RejectedUsageService;
import com.atharva.erp_telecom.usage.ReplayResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 4 step 4: rejected usage is replayed or discarded. It is 5 January 2027; January has no period yet. */
@AutoConfigureMockMvc
class RejectedUsageRepairIntegrationTest extends ReconciliationTestBase {

    @TestConfiguration
    static class FifthOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-05T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired RejectedUsageService service;
    @Autowired RecordChecks recordChecks;
    @Autowired BalanceCheck balanceCheck;
    @Autowired MockMvc mvc;

    private int offset;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM rejected_usage");
        jdbc.update("DELETE FROM mediated_usage WHERE status = 'RATED'");
        jdbc.update("UPDATE contracts SET subscriber_id = 'SUB-1001' WHERE contract_id = 1");
        jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 1");
    }

    private static String json(String eventId, String subscriber, String quantity) {
        return """
                {"schemaVersion":1,"eventId":"%s","sourceSystem":"SW1","companyCode":"PHOTON_MH","subscriberId":"%s",
                 "usageType":"VOICE","quantity":"%s","unit":"SECONDS","occurredAt":"2026-12-10T10:15:30Z"}
                """.formatted(eventId, subscriber, quantity);
    }

    private Long rejected(String eventId, String payload) {
        return jdbc.queryForObject("""
                INSERT INTO rejected_usage (original_topic, original_partition, original_offset, original_timestamp,
                                            payload, source_system, source_event_id, reason, recorded_on)
                VALUES ('usage.events.v1', 0, ?, TIMESTAMPTZ '2026-12-10T10:16:00Z' + ? * INTERVAL '1 second',
                        ?, ?, ?, 'first reason', NOW()) RETURNING id
                """, Long.class, ++offset, offset, payload, eventId == null ? null : "SW1", eventId);
    }

    private void contractFor(String subscriber) {
        jdbc.update("UPDATE contracts SET subscriber_id = ? WHERE contract_id = 1", subscriber);
    }

    private List<Finding> findings(CheckCode check) {
        ReconciliationScope scope = ReconciliationScope.of(YEAR_END, Instant.now(), ledgerZone);
        assertThat(balanceCheck.run(scope)).isEmpty();
        return recordChecks.run(scope).stream().filter(f -> f.check() == check).toList();
    }

    private Map<String, Object> usageRow(String eventId) {
        return jdbc.queryForMap("SELECT * FROM mediated_usage WHERE source_event_id = ?", eventId);
    }

    private long journalsOf(String eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE source_transaction_id = ?", Long.class, "SW1:" + eventId);
    }

    @Test
    void anEventIsChargedOnceItsCauseIsFixed() {
        rejected("late-contract", json("late-contract", "SUB-NEW", "100"));

        ReplayResult tooEarly = service.replay("SW1", "late-contract");
        assertThat(tooEarly.open()).isTrue();
        assertThat(tooEarly.messages()).singleElement().satisfies(m -> {
            assertThat(m.accepted()).isFalse();
            assertThat(m.result()).startsWith("InvalidUsageEventException: No subscription in service for subscriberId=SUB-NEW");
        });
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).singleElement()
                .satisfies(f -> assertThat(f.message()).contains("SUB-NEW").doesNotContain("first reason"));

        contractFor("SUB-NEW");
        ReplayResult replay = service.replay("SW1", "late-contract");
        assertThat(replay.open()).isFalse();
        assertThat(replay.usageStatus()).isEqualTo(MediationStatus.POSTED);
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).isEmpty();
        assertThat(service.open()).isEmpty();

        assertThatThrownBy(() -> service.replay("SW1", "late-contract")).isInstanceOf(RepairRefusedException.class);
        assertThat(journalsOf("late-contract")).isEqualTo(1);
    }

    @Test
    void theFirstVersionIsChargedAndAnotherIsOneConflictHoweverOftenItIsReplayed() {
        rejected("two-versions", json("two-versions", "SUB-1001", "100"));
        rejected("two-versions", json("two-versions", "SUB-1001", "999"));

        assertThat(service.replay("SW1", "two-versions").messages())
                .extracting(ReplayResult.Message::result).containsExactly("POSTED", "DUPLICATE");
        assertThatThrownBy(() -> service.replay("SW1", "two-versions")).isInstanceOf(RepairRefusedException.class);

        Map<String, Object> row = usageRow("two-versions");
        assertThat(row.get("amount").toString()).isEqualTo("10.00");
        assertThat(row.get("payload_mismatch_count")).isEqualTo(1);
    }

    @Test
    void aMalformedFirstVersionDoesNotHoldUpAValidOne() {
        rejected("resent", json("resent", "SUB-1001", "-5"));
        rejected("resent", json("resent", "SUB-1001", "100"));

        ReplayResult replay = service.replay("SW1", "resent");
        assertThat(replay.messages()).extracting(ReplayResult.Message::accepted).containsExactly(false, true);
        assertThat(replay.usageStatus()).isEqualTo(MediationStatus.POSTED);
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).isEmpty();
    }

    @Test
    void aFailureThatMayPassStopsTheReplaySoANewerVersionCannotOvertake() {
        // The first version cannot even be rated because the table is out of reach, as in a database fault.
        rejected("outage", json("outage", "SUB-1001", "100"));
        rejected("outage", json("outage", "SUB-1001", "999"));
        jdbc.execute("ALTER TABLE contracts RENAME TO contracts_away");
        try {
            ReplayResult replay = service.replay("SW1", "outage");
            assertThat(replay.open()).isTrue();
            assertThat(replay.messages()).hasSize(1);
        } finally {
            jdbc.execute("ALTER TABLE contracts_away RENAME TO contracts");
        }
        service.replay("SW1", "outage");
        assertThat(usageRow("outage").get("amount").toString()).isEqualTo("10.00");
    }

    @Test
    void usageThatIsRatedButCannotBePostedIsLeftToTheRetry() {
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = 1");
        rejected("no-period", json("no-period", "SUB-1001", "100"));

        ReplayResult replay = service.replay("SW1", "no-period");
        assertThat(replay.open()).isFalse();
        assertThat(replay.usageStatus()).isEqualTo(MediationStatus.RATED);
        assertThat(replay.messages().get(0).accepted()).isFalse();
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).isEmpty();

        jdbc.update("UPDATE mediated_usage SET created_on = created_on - INTERVAL '16 minutes' WHERE source_event_id = 'no-period'");
        assertThat(findings(CheckCode.C4_RATED_NOT_POSTED)).hasSize(1);
    }

    @Test
    void aDiscardedEventIsNoLongerReportedOrReplayable() {
        String payload = json("test-call", "SUB-TEST", "100");
        rejected("test-call", payload);
        rejected("test-call", payload);

        assertThat(service.discardEvent("SW1", "test-call", "Test call by the network team", "asha")).isEqualTo(2);
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).isEmpty();
        assertThat(service.open()).isEmpty();
        assertThat(jdbc.queryForList("SELECT * FROM rejected_usage")).allSatisfy(row -> {
            assertThat(row.get("payload")).isEqualTo(payload);
            assertThat(row.get("discarded_by")).isEqualTo("asha");
            assertThat(row.get("discard_reason")).isEqualTo("Test call by the network team");
        });

        contractFor("SUB-TEST");
        assertThatThrownBy(() -> service.replay("SW1", "test-call")).isInstanceOf(RepairRefusedException.class);
        assertThatThrownBy(() -> service.discardEvent("SW1", "test-call", "again", "ravi")).isInstanceOf(RepairRefusedException.class);
        assertThat(journalsOf("test-call")).isZero();

        rejected("test-call", payload);   // sent once more after the decision
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).singleElement()
                .satisfies(f -> assertThat(f.message()).startsWith("Rejected 1 time(s)"));
    }

    @Test
    void anEventThatHasBecomeUsageCannotBeDiscarded() {
        rejected("call-1", json("call-1", "SUB-UNKNOWN", "125"));   // call-1 was charged in cleanBooks
        assertThatThrownBy(() -> service.discardEvent("SW1", "call-1", "not needed", "asha"))
                .isInstanceOf(RepairRefusedException.class);
        assertThatThrownBy(() -> service.discardEvent("SW1", "never-seen", "not needed", "asha"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void anUnreadableMessageIsDiscardedByItsId() {
        Long broken = rejected(null, "{not json");
        Long other = rejected(null, "also not json");
        Long readable = rejected("readable", json("readable", "SUB-UNKNOWN", "100"));

        service.discardMessage(broken, "Garbage from a load test", "asha");
        assertThat(findings(CheckCode.C1_REJECTED_USAGE)).extracting(Finding::recordRef)
                .containsExactly("rejected:message:" + other, "rejected:event:SW1:readable");
        assertThatThrownBy(() -> service.discardMessage(broken, "again", "asha")).isInstanceOf(RepairRefusedException.class);
        assertThatThrownBy(() -> service.discardMessage(readable, "x", "asha"))
                .isInstanceOf(RepairRefusedException.class).hasMessageContaining("discard the event");
        assertThatThrownBy(() -> service.discardMessage(-1L, "x", "asha")).isInstanceOf(ResourceNotFoundException.class);
    }

    private static MockHttpServletRequestBuilder postJson(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    @WithMockUser(username = "asha", roles = "ADMIN")
    void theEndpointsListReplayAndDiscard() throws Exception {
        rejected("rest-1", json("rest-1", "SUB-1001", "100"));
        rejected("rest-2", json("rest-2", "SUB-UNKNOWN", "100"));
        Long broken = rejected(null, "{not json");
        String event1 = "{\"sourceSystem\":\"SW1\",\"eventId\":\"rest-1\"}";

        mvc.perform(get("/dev/usage/rejected")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0].eventId").value("rest-1"));
        mvc.perform(postJson("/dev/usage/rejected/replays", event1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(false)).andExpect(jsonPath("$.usageStatus").value("POSTED"));
        mvc.perform(postJson("/dev/usage/rejected/replays", event1)).andExpect(status().isConflict());
        mvc.perform(postJson("/dev/usage/rejected/replays", "{\"sourceSystem\":\"SW1\",\"eventId\":\"nope\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(postJson("/dev/usage/rejected/discards", "{\"sourceSystem\":\"SW1\",\"eventId\":\"rest-2\"}"))
                .andExpect(status().isBadRequest());   // no reason given
        mvc.perform(postJson("/dev/usage/rejected/discards",
                "{\"sourceSystem\":\"SW1\",\"eventId\":\"rest-2\",\"reason\":\"Test SIM\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT discarded_by FROM rejected_usage WHERE source_event_id = 'rest-2'", String.class))
                .isEqualTo("asha");
        mvc.perform(postJson("/dev/usage/rejected/messages/" + broken + "/discard", "{\"reason\":\"Garbage\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/dev/usage/rejected")).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @WithMockUser(roles = "USER")
    void theEndpointsNeedTheAdminRole() throws Exception {
        mvc.perform(get("/dev/usage/rejected")).andExpect(status().isForbidden());
        mvc.perform(postJson("/dev/usage/rejected/replays", "{\"sourceSystem\":\"SW1\",\"eventId\":\"x\"}"))
                .andExpect(status().isForbidden());
    }
}
