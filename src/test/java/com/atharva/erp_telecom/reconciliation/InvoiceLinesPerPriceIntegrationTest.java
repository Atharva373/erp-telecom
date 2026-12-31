package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillRunResult;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 5 step 4: the voice price changes on 16 January, in the middle of the January cycle. */
@AutoConfigureMockMvc
@TestPropertySource(properties = "photon.dev.endpoints.enabled=true")
class InvoiceLinesPerPriceIntegrationTest extends ReconciliationTestBase {

    private static final LocalDate JANUARY_END = LocalDate.parse("2027-01-31");

    @Autowired MockMvc mvc;
    @Autowired ReconciliationService reconciliation;

    private void call(String eventId, String seconds, String occurredAt) {
        pipeline.handle(new UsageEvent(1, eventId, "SW1", "PHOTON_MH", "SUB-1001", UsageType.VOICE,
                new BigDecimal(seconds), UsageUnit.SECONDS, Instant.parse(occurredAt)));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void aPriceChangeInsideTheCycleGivesTwoLinesAndCleanBooks() throws Exception {
        // An existing database has the old column, which would round 0.0125 to 0.01.
        jdbc.execute("ALTER TABLE invoice_items ALTER COLUMN unit_price TYPE numeric(38,2)");
        jdbc.execute(Files.readString(Path.of("docs/demo/slice5-upgrade.sql")));
        jdbc.update("""
                INSERT INTO posting_periods (id, company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (2, 1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW())""");
        jdbc.update("""
                INSERT INTO usage_rate (charge_plan_id, usage_type, rate_per_unit, effective_from, reason, created_by, created_on)
                VALUES (1, 'VOICE', 0.0125, '2027-01-16', 'Test', 'test', NOW())""");
        call("new-1", "100", "2027-01-15T18:30:00Z");   // 16 Jan 00:00:00 in India: 1.25
        call("old-1", "60", "2027-01-15T18:29:59Z");    // one second earlier: 6.00
        call("new-2", "60", "2027-01-20T10:00:00Z");    // 0.75

        BillRunResult result = billRun.run(JANUARY_END);

        assertThat(result.invoicesCreated()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        mvc.perform(get("/dev/billing/invoices/" + result.invoiceNumbers().get(0))).andExpect(status().isOk())
                .andExpect(jsonPath("$.subTotal").value(8.01))
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[0].usageType").value("VOICE"))
                .andExpect(jsonPath("$.lines[0].ratePerUnit").value(0.1))
                .andExpect(jsonPath("$.lines[0].quantity").value(60.0))
                .andExpect(jsonPath("$.lines[0].amount").value(6.0))
                .andExpect(jsonPath("$.lines[1].usageType").value("VOICE"))
                .andExpect(jsonPath("$.lines[1].ratePerUnit").value(0.0125))
                .andExpect(jsonPath("$.lines[1].records").value(2))
                .andExpect(jsonPath("$.lines[1].quantity").value(160.0))
                .andExpect(jsonPath("$.lines[1].amount").value(2.0))
                .andExpect(jsonPath("$.lines[2].usageType").value("DATA"))   // the December session that arrived late
                .andExpect(jsonPath("$.journal.balanced").value(true));
        assertThat(reconciliation.run(JANUARY_END).getStatus()).hasToString("BALANCED");
    }
}
