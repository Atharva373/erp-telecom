package com.atharva.erp_telecom.demo;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What GST law wants on an invoice is copied onto it, and nothing is billed without it. */
class InvoiceDetailsIntegrationTest extends DemoIntegrationTestBase {

    private Map<String, Object> firstInvoiceOf(String customer) {
        return jdbc.queryForMap("SELECT * FROM invoice WHERE customer_name = ? ORDER BY invoice_id LIMIT 1", customer);
    }

    @Test
    void anInvoiceKeepsTheAddressOfTheDayItWasIssued() throws Exception {
        Map<String, Object> invoice = firstInvoiceOf("Example Traders Pvt Ltd");
        assertThat(invoice).containsEntry("seller_name", "Photon Networks LLP - Maharashtra")
                .containsEntry("seller_address", "1 Example Road\nMumbai 400001")
                .containsEntry("seller_gstin", "27AAAAA0000A1Z2").containsEntry("seller_state_code", "27")
                .containsEntry("customer_address", "4 Market Street\nBengaluru").containsEntry("customer_state_code", "29")
                .containsEntry("place_of_supply", "29");
        assertThat(invoice.get("gst_rate")).hasToString("18.000");
        assertThat(jdbc.queryForList("SELECT DISTINCT service_code FROM invoice_items", String.class)).containsExactly("998413");

        mvc.perform(patch("/customers/" + invoice.get("business_entity_id")).header(HttpHeaders.AUTHORIZATION, bearer("admin"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"addressLine1\": \"9 New Street\"}")).andExpect(status().isOk());
        assertThat(firstInvoiceOf("Example Traders Pvt Ltd")).isEqualTo(invoice);
    }

    @Test
    void aCompanyWithoutAGstinCannotBillAndNoNumberIsLost() throws Exception {
        LocalDate endOfMonth = LocalDate.now().withDayOfMonth(1).plusMonths(1).minusDays(1);
        long before = count("invoice");
        String gstin = jdbc.queryForObject("SELECT gst_number FROM companies", String.class);
        jdbc.update("UPDATE companies SET gst_number = NULL");
        run(endOfMonth).andExpect(jsonPath("$.failed").value(2)).andExpect(jsonPath("$.invoicesCreated").value(0))
                .andExpect(jsonPath("$.problems.length()").value(1))
                .andExpect(jsonPath("$.problems[0]").value("Company PHOTON_MH cannot bill yet. It needs a valid gstNumber of its own state"));
        assertThat(count("invoice")).isEqualTo(before);

        jdbc.update("UPDATE companies SET gst_number = ?", gstin);
        run(endOfMonth).andExpect(jsonPath("$.failed").value(0)).andExpect(jsonPath("$.invoicesCreated").value(2))
                .andExpect(jsonPath("$.problems").isEmpty());
        // In each financial year the numbers go up by one.
        List<Long> gaps = jdbc.queryForList("""
                SELECT MAX(right(invoice_number, 6)::int) - COUNT(*) FROM invoice GROUP BY left(invoice_number, 7)""", Long.class);
        assertThat(gaps).isNotEmpty().containsOnly(0L);
    }

    private ResultActions run(LocalDate day) throws Exception {
        return mvc.perform(post("/dev/billing/runs").param("runDate", day.toString())
                .header(HttpHeaders.AUTHORIZATION, bearer("admin"))).andExpect(status().isOk());
    }
}
