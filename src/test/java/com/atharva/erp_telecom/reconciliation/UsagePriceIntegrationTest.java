package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 5 step 3: prices over HTTP. The books hold call-1 and call-2 (voice, invoiced) and late (data, not invoiced), all used on 10 December. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "photon.dev.endpoints.enabled=true")
@WithMockUser(username = "asha", roles = "ADMIN")
class UsagePriceIntegrationTest extends ReconciliationTestBase {

    @Autowired MockMvc mvc;
    @Autowired ReconciliationService reconciliation;

    @AfterEach
    void onlyTheSeedPrices() {
        jdbc.update("DELETE FROM usage_rate WHERE created_by <> 'seed'");
    }

    private ResultActions add(String type, String rate, String from) throws Exception {
        return addTo(1, type, rate, from, "Tariff change");
    }

    private ResultActions addTo(long plan, String type, String rate, String from, String reason) throws Exception {
        return mvc.perform(post("/dev/usage/prices").contentType(MediaType.APPLICATION_JSON).content("""
                {"chargePlanId": %d, "usageType": "%s", "ratePerUnit": %s, "effectiveFrom": "%s", "reason": "%s"}
                """.formatted(plan, type, rate, from, reason)));
    }

    private long added() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM usage_rate WHERE created_by <> 'seed'", Long.class);
    }

    @Test
    void aPriceThatStartsAfterAllUsageAffectsNoCharge() throws Exception {
        add("VOICE", "0.12", "2026-12-20").andExpect(status().isOk())
                .andExpect(jsonPath("$.price.ratePerUnit").value(0.12))
                .andExpect(jsonPath("$.price.perUnit").value("SECONDS"))
                .andExpect(jsonPath("$.price.createdBy").value("asha"))
                .andExpect(jsonPath("$.price.lastDay").isEmpty())
                .andExpect(jsonPath("$.affectedCharges.total").value(0));
    }

    @Test
    void aBackdatedPriceCountsTheChargesThatC2ThenReports() throws Exception {
        add("VOICE", "0.12", "2026-12-10").andExpect(status().isOk())
                .andExpect(jsonPath("$.affectedCharges.total").value(2))
                .andExpect(jsonPath("$.affectedCharges.invoiced").value(2));
        add("DATA", "0.02", "2026-12-01").andExpect(status().isOk())
                .andExpect(jsonPath("$.affectedCharges.total").value(1))
                .andExpect(jsonPath("$.affectedCharges.invoiced").value(0));

        Long run = reconciliation.run(YEAR_END).getId();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_finding WHERE run_id = ? AND check_code = 'C2_RATING'",
                Long.class, run)).isEqualTo(3);
    }

    @Test
    void onlyUsageUpToTheNextPriceCounts() throws Exception {
        add("VOICE", "0.10", "2026-12-08").andExpect(status().isOk());
        add("VOICE", "0.50", "2026-12-05").andExpect(status().isOk())
                .andExpect(jsonPath("$.price.lastDay").value("2026-12-07"))
                .andExpect(jsonPath("$.affectedCharges.total").value(0));
    }

    @Test
    void usageOlderThanThePriceTableIsFoundThroughItsContract() throws Exception {
        jdbc.update("CREATE TABLE links AS SELECT id, usage_rate_id FROM mediated_usage");
        try {
            jdbc.update("UPDATE mediated_usage SET usage_rate_id = NULL");
            add("VOICE", "0.12", "2026-12-10").andExpect(jsonPath("$.affectedCharges.total").value(2));
        } finally {
            jdbc.update("UPDATE mediated_usage m SET usage_rate_id = l.usage_rate_id FROM links l WHERE l.id = m.id");
            jdbc.execute("DROP TABLE links");
        }
    }

    @Test
    void theListShowsWhenEachPriceEndsAndWhichEntriesWereReplaced() throws Exception {
        add("DATA", "0.50", "2027-01-01");
        add("DATA", "0.05", "2027-01-01");   // puts the typing mistake above right
        mvc.perform(get("/dev/usage/prices").param("chargePlanId", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].usageType").value("DATA"))
                .andExpect(jsonPath("$[0].ratePerUnit").value(0.05))
                .andExpect(jsonPath("$[0].replaced").value(false))
                .andExpect(jsonPath("$[0].lastDay").isEmpty())
                .andExpect(jsonPath("$[1].ratePerUnit").value(0.5))
                .andExpect(jsonPath("$[1].replaced").value(true))
                .andExpect(jsonPath("$[1].lastDay").isEmpty())
                .andExpect(jsonPath("$[2].ratePerUnit").value(0.1))
                .andExpect(jsonPath("$[2].lastDay").value("2026-12-31"))
                .andExpect(jsonPath("$[3].usageType").value("SMS"))
                .andExpect(jsonPath("$[3].lastDay").isEmpty())
                .andExpect(jsonPath("$[4].usageType").value("VOICE"));
    }

    @Test
    void sendingTheSamePriceTwiceAddsItOnce() throws Exception {
        add("SMS", "0.20", "2027-01-01").andExpect(status().isOk());
        add("SMS", "0.200", "2027-01-01").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The SMS price on charge plan 1 from 2027-01-01 is already 0.200"));
        assertThat(added()).isEqualTo(1);
    }

    @Test
    void zeroIsAValidPriceButBadInputIsRefused() throws Exception {
        add("SMS", "0", "2027-01-01").andExpect(status().isOk());
        add("SMS", "-0.1", "2027-02-01").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.ratePerUnit").exists());
        add("SMS", "0.1234567", "2027-02-01").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.ratePerUnit").exists());
        addTo(1, "SMS", "0.1", "2027-02-01", " ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.reason").exists());
        addTo(99, "SMS", "0.1", "2027-02-01", "x").andExpect(status().isNotFound());
        mvc.perform(get("/dev/usage/prices").param("chargePlanId", "99")).andExpect(status().isNotFound());
        assertThat(added()).isEqualTo(1);
    }

    @Test
    @WithMockUser(roles = "USER")
    void needsTheAdminRole() throws Exception {
        add("VOICE", "0.12", "2027-01-01").andExpect(status().isForbidden());
        mvc.perform(get("/dev/usage/prices").param("chargePlanId", "1")).andExpect(status().isForbidden());
        assertThat(added()).isZero();
    }
}
