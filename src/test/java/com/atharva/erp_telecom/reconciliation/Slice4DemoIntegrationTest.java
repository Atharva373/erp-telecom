package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The demo of slice 4, on data like the demo database: reconciliation finds a rejected event and an undecided
 * conflict on an invoiced charge, both get repaired, and the next reconciliation finds nothing.
 */
@AutoConfigureMockMvc
class Slice4DemoIntegrationTest extends ReconciliationTestBase {

    @TestConfiguration
    static class TwentyThirdOfDecember {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired MockMvc mvc;

    private void script(String name) {
        new ResourceDatabasePopulator(new FileSystemResource("docs/demo/" + name)).execute(jdbc.getDataSource());
    }

    private ResultActions send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions reconcile() throws Exception {
        return mvc.perform(post("/dev/reconciliation/runs").param("asOf", "2026-12-31")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "demo", roles = "ADMIN")
    void everyFindingIsRepaired() throws Exception {
        // An existing database has the conflict only as a counter and no rule for credit notes.
        jdbc.update("DELETE FROM posting_rule_lines WHERE posting_rule_id = 3");
        jdbc.update("DELETE FROM posting_rules WHERE id = 3");
        jdbc.update("UPDATE mediated_usage SET payload_mismatch_count = 1 WHERE source_event_id = 'call-1'");
        script("slice4-upgrade.sql");
        jdbc.update("""
                INSERT INTO rejected_usage (original_topic, original_partition, original_offset, original_timestamp,
                                            payload, source_system, source_event_id, reason, recorded_on)
                VALUES ('usage.events.v1', 0, 1, '2026-12-10T10:16:00Z', ?, 'SW1', 'unknown-1', 'No ACTIVE contract', NOW())
                """, """
                {"schemaVersion":1,"eventId":"unknown-1","sourceSystem":"SW1","companyCode":"PHOTON_MH",
                 "subscriberId":"SUB-UNKNOWN","usageType":"VOICE","quantity":"60","unit":"SECONDS",
                 "occurredAt":"2026-12-10T10:15:30Z"}
                """);
        reconcile().andExpect(jsonPath("$.status").value("DIFFERENCES"))
                .andExpect(jsonPath("$.errorCount").value(1)).andExpect(jsonPath("$.warningCount").value(1));

        script("slice4-demo.sql");
        send("/dev/usage/rejected/replays", "{\"sourceSystem\":\"SW1\",\"eventId\":\"unknown-1\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.usageStatus").value("POSTED"));
        send("/dev/usage/corrections", """
                {"sourceSystem":"SW1","eventId":"call-1","version":1,"reason":"The switch confirmed 100 seconds",
                 "corrected":{"companyCode":"PHOTON_MH","subscriberId":"SUB-1001","usageType":"VOICE",
                              "quantity":100,"unit":"SECONDS","occurredAt":"2026-12-10T10:15:30Z"}}
                """).andExpect(status().isOk()).andExpect(jsonPath("$.creditNoteNumber").value("CN-PHOTON_MH-000001"));
        Long conflict = jdbc.queryForObject("SELECT id FROM usage_conflict", Long.class);
        send("/dev/usage/conflicts/" + conflict + "/dismiss", "{\"reason\":\"Corrected to 100 seconds\"}")
                .andExpect(status().isOk());

        reconcile().andExpect(jsonPath("$.status").value("BALANCED"))
                .andExpect(jsonPath("$.errorCount").value(0)).andExpect(jsonPath("$.warningCount").value(0));
    }
}
