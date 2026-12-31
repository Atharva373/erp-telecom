package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 7 from start to end: a customer with fees gets three invoices, and leaves in the middle of the last cycle. */
class FeesToInvoiceIntegrationTest extends CustomerJourneyTestBase {

    private ResultActions terminate(int subscription, String endDate) throws Exception {
        return send("AGENT", "/subscriptions/" + subscription + "/terminate",
                "{\"endDate\": \"" + endDate + "\", \"reason\": \"Moved away\"}");
    }

    @Test
    void aSubscriptionWithFeesFromTheFirstInvoiceToTheLast() throws Exception {
        startCustomer();

        // First invoice: the one-off fee, 21 of 31 days, and the call
        billOn("2027-01-05", "2027-01-04")
                .andExpect(jsonPath("$.billingAccountId").value(account))
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[0].feeType").value("ONE_OFF"))
                .andExpect(jsonPath("$.lines[0].amount").value(500.0))
                .andExpect(jsonPath("$.lines[1].feeType").value("MONTHLY"))
                .andExpect(jsonPath("$.lines[1].firstDay").value("2026-12-15"))
                .andExpect(jsonPath("$.lines[1].lastDay").value("2027-01-04"))
                .andExpect(jsonPath("$.lines[1].amount").value(338.03))
                .andExpect(jsonPath("$.lines[2].usageType").value("VOICE"))
                .andExpect(jsonPath("$.subTotal").value(847.03)).andExpect(jsonPath("$.igst").value(152.47))
                .andExpect(jsonPath("$.totalAmount").value(999.5));
        expectBalanced("2027-01-06");

        // Second invoice: a whole month without any usage
        billOn("2027-02-05", "2027-02-04")
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andExpect(jsonPath("$.subTotal").value(499.0)).andExpect(jsonPath("$.totalAmount").value(588.82));

        // The customer leaves, but not before the last day that is already invoiced
        now = Instant.parse("2027-02-14T05:00:00Z");
        terminate(subscription, "2027-02-03").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already invoiced up to 2027-02-04")));
        terminate(subscription, "2027-02-14").andExpect(status().isOk());

        // Last invoice: 10 of the 28 days from 5 February to 4 March
        billOn("2027-03-05", "2027-03-04")
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andExpect(jsonPath("$.lines[0].lastDay").value("2027-02-14"))
                .andExpect(jsonPath("$.subTotal").value(178.21));
        expectBalanced("2027-03-06");
    }
}
