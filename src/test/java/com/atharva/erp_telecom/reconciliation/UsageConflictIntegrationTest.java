package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.mediation.UsageConflictService;
import com.atharva.erp_telecom.usage.UsageOutcome;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 4 step 5: a resend with other content is kept until a person decides. */
@AutoConfigureMockMvc
class UsageConflictIntegrationTest extends ReconciliationTestBase {

    @Autowired UsageConflictService service;
    @Autowired RecordChecks recordChecks;
    @Autowired MockMvc mvc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM usage_conflict");
        jdbc.update("UPDATE mediated_usage SET payload_mismatch_count = 0");
    }

    private void resend(String eventId, String quantity) {
        assertThat(send(eventId, UsageType.VOICE, quantity, UsageUnit.SECONDS)).isEqualTo(UsageOutcome.DUPLICATE);
    }

    private List<Map<String, Object>> conflicts() {
        return jdbc.queryForList("SELECT * FROM usage_conflict ORDER BY id");
    }

    private List<Finding> c3() {
        return recordChecks.run(ReconciliationScope.of(YEAR_END, Instant.now(), ledgerZone)).stream()
                .filter(f -> f.check() == CheckCode.C3_CONFLICTING_PAYLOAD).toList();
    }

    @Test
    void eachDifferentVersionIsKeptOnceAndTheChargeStays() {
        resend("call-1", "125.0");   // same content, written differently
        assertThat(conflicts()).isEmpty();

        resend("call-1", "999");
        resend("call-1", "999.000");
        resend("call-1", "130");
        assertThat(conflicts()).extracting(c -> c.get("quantity").toString()).containsExactly("999.000000", "130.000000");
        assertThat(conflicts()).allSatisfy(c -> {
            assertThat(c.get("status")).isEqualTo("OPEN");
            assertThat(c.get("subscriber_id")).isEqualTo("SUB-1001");
        });
        assertThat(jdbc.queryForObject("SELECT amount FROM mediated_usage WHERE source_event_id = 'call-1'", String.class))
                .isEqualTo("12.50");
        assertThat(c3()).singleElement().satisfies(f -> {
            assertThat(f.recordRef()).isEqualTo("usage:SW1:call-1");
            assertThat(f.message()).startsWith("2 different version(s) wait for a decision")
                    .endsWith(conflicts().get(0).get("id") + ", " + conflicts().get(1).get("id"));
        });
    }

    @Test
    void theSameVersionArrivingOnTwoThreadsIsSavedOnce() {
        List<CompletableFuture<Void>> deliveries = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            deliveries.add(CompletableFuture.runAsync(() -> resend("call-2", "777")));
        }
        deliveries.forEach(CompletableFuture::join);
        assertThat(conflicts()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT payload_mismatch_count FROM mediated_usage WHERE source_event_id = 'call-2'",
                Integer.class)).isEqualTo(8);
    }

    @Test
    void aDismissedVersionStaysDismissedButANewOneIsReported() {
        resend("call-1", "999");
        Long id = (Long) conflicts().get(0).get("id");
        service.dismiss(id, "The switch confirmed 125 seconds", "asha");
        assertThat(c3()).isEmpty();
        assertThat(service.open()).isEmpty();
        assertThat(conflicts().get(0)).containsEntry("decided_by", "asha")
                .containsEntry("decision_reason", "The switch confirmed 125 seconds");

        resend("call-1", "999");
        assertThat(c3()).isEmpty();
        resend("call-1", "130");
        assertThat(c3()).hasSize(1);

        assertThatThrownBy(() -> service.dismiss(id, "again", "ravi")).isInstanceOf(RepairRefusedException.class);
        assertThatThrownBy(() -> service.dismiss(-1L, "x", "ravi")).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void theUpgradeScriptGivesOldMismatchesOneOpenConflict() {
        jdbc.update("UPDATE mediated_usage SET payload_mismatch_count = 2 WHERE source_event_id = 'call-1'");
        ResourceDatabasePopulator upgrade = new ResourceDatabasePopulator(new FileSystemResource("docs/demo/slice4-upgrade.sql"));
        upgrade.execute(jdbc.getDataSource());
        upgrade.execute(jdbc.getDataSource());

        assertThat(conflicts()).singleElement().satisfies(c -> assertThat(c.get("quantity")).isNull());
        assertThat(c3()).hasSize(1);
        service.dismiss((Long) conflicts().get(0).get("id"), "Demo resend", "asha");
        upgrade.execute(jdbc.getDataSource());
        assertThat(c3()).isEmpty();
    }

    @Test
    @WithMockUser(username = "asha", roles = "ADMIN")
    void theEndpointsShowBothVersionsAndDismiss() throws Exception {
        resend("call-1", "999");
        jdbc.update("""
                INSERT INTO usage_conflict (source_system, source_event_id, payload_hash, received_on, status)
                VALUES ('SW1', 'call-2', 'NOT_STORED', NOW(), 'OPEN')
                """);
        String path = "/dev/usage/conflicts/" + conflicts().get(0).get("id") + "/dismiss";

        mvc.perform(get("/dev/usage/conflicts")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].charged.quantity").value(125.0))
                .andExpect(jsonPath("$[0].received.quantity").value(999.0))
                .andExpect(jsonPath("$[1].received").isEmpty());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        String body = "{\"reason\":\"Checked with the switch\"}";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        assertThat(conflicts().get(0).get("decided_by")).isEqualTo("asha");
    }

    @Test
    @WithMockUser(roles = "USER")
    void theEndpointsNeedTheAdminRole() throws Exception {
        mvc.perform(get("/dev/usage/conflicts")).andExpect(status().isForbidden());
    }
}
