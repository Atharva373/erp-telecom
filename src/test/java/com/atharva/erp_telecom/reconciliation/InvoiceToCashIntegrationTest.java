package com.atharva.erp_telecom.reconciliation;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 8 from start to end, the example of the design: a cheque that pays two invoices comes back from the bank. */
class InvoiceToCashIntegrationTest extends CustomerJourneyTestBase {

    private void expectBalance(double owes, double overdue, double unused, int openInvoices) throws Exception {
        as("AGENT", get("/billing-accounts/" + account + "/balance")).andExpect(status().isOk())
                .andExpect(jsonPath("$.owes").value(owes)).andExpect(jsonPath("$.overdue").value(overdue))
                .andExpect(jsonPath("$.unusedMoney").value(unused))
                .andExpect(jsonPath("$.openInvoices.length()").value(openInvoices));
    }

    private ResultActions receivables(String asOf, double owes, double notDue, double days1To30, double unused) throws Exception {
        return as("FINANCE", get("/receivables").param("asOf", asOf)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts.length()").value(1))
                .andExpect(jsonPath("$.accounts[0].customer").value("Asha Rao"))
                .andExpect(jsonPath("$.accounts[0].owes").value(owes))
                .andExpect(jsonPath("$.accounts[0].invoices.notDue").value(notDue))
                .andExpect(jsonPath("$.accounts[0].invoices.days1To30").value(days1To30))
                .andExpect(jsonPath("$.accounts[0].unusedMoney").value(unused))
                .andExpect(jsonPath("$.totals[0].owes").value(owes));
    }

    @Test
    void aChequeIsUsedForTwoInvoicesAndThenReturned() throws Exception {
        startCustomer();
        billOn("2027-01-05", "2027-01-04").andExpect(jsonPath("$.totalAmount").value(999.5));
        expectBalance(999.5, 0, 0, 1);

        // 10 January: a cheque of 1,200.00
        now = Instant.parse("2027-01-10T05:00:00Z");
        ResultActions payment = send("FINANCE", "/billing-accounts/" + account + "/payments", """
                {"amount": 1200.00, "method": "CHEQUE", "reference": "004512", "receivedOn": "2027-01-10"}
                """).andExpect(status().isCreated())
                .andExpect(jsonPath("$.pays[0].amount").value(999.5)).andExpect(jsonPath("$.unused").value(200.5));
        String number = JsonPath.read(payment.andReturn().getResponse().getContentAsString(), "$.paymentNumber");
        expectBalance(-200.5, 0, 200.5, 0);

        // 5 February: the next invoice takes the rest
        billOn("2027-02-05", "2027-02-04").andExpect(jsonPath("$.totalAmount").value(588.82))
                .andExpect(jsonPath("$.paid").value(200.5)).andExpect(jsonPath("$.open").value(388.32));
        expectBalance(388.32, 0, 0, 1);

        // 6 February: the call on the first invoice was wrong, and that invoice is paid already
        now = Instant.parse("2027-02-06T05:00:00Z");
        send("ADMIN", "/dev/usage/corrections/cancel", """
                {"sourceSystem": "SW1", "eventId": "call", "version": 1, "reason": "Wrong call"}
                """).andExpect(status().isOk());
        expectBalance(377.7, 0, 0, 1);
        expectBalanced("2027-02-06");

        // 10 February: the bank returns the cheque
        now = Instant.parse("2027-02-10T05:00:00Z");
        send("FINANCE", "/payments/" + number + "/reverse", "{\"reason\": \"Returned by the bank\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.reversed").value(true));
        expectBalance(1577.7, 988.88, 0, 2);
        expectBalanced("2027-02-10");

        // Every earlier day still shows what was known then
        receivables("2027-01-04", 999.5, 999.5, 0, 0);
        receivables("2027-01-10", -200.5, 0, 0, 200.5);
        receivables("2027-02-05", 388.32, 388.32, 0, 0);
        receivables("2027-02-06", 377.7, 377.7, 0, 0);
        receivables("2027-02-10", 1577.7, 588.82, 988.88, 0);
        expectBalanced("2027-01-10");
        expectBalanced("2027-02-05");
    }
}
