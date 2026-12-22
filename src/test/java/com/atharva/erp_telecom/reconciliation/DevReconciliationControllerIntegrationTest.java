package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 3 step 6: the endpoints over HTTP, with the real service behind them. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "photon.dev.endpoints.enabled=true")
class DevReconciliationControllerIntegrationTest extends ReconciliationTestBase {

    @Autowired MockMvc mvc;

    @Test
    @WithMockUser(roles = "ADMIN")
    void startsARunAndReadsItBack() throws Exception {
        jdbc.update("UPDATE invoice SET sub_total = 20.00");
        mvc.perform(post("/dev/reconciliation/runs").param("asOf", "2026-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DIFFERENCES"));
        mvc.perform(get("/dev/reconciliation/runs/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.asOf").value("2026-12-31"))
                .andExpect(jsonPath("$.errorAmount").value(1.5))
                .andExpect(jsonPath("$.findings.length()").value(1))
                .andExpect(jsonPath("$.findings[0].check").value("C7_INVOICE_USAGE"))
                .andExpect(jsonPath("$.findings[0].record").value("invoice:INV-PHOTON_MH-000001"))
                .andExpect(jsonPath("$.findings[0].difference").value(1.5));
        mvc.perform(get("/dev/reconciliation/runs/999")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "USER")
    void needsTheAdminRole() throws Exception {
        mvc.perform(post("/dev/reconciliation/runs").param("asOf", "2026-12-31")).andExpect(status().isForbidden());
    }
}
