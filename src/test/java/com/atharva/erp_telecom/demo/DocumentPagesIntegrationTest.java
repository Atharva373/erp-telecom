package com.atharva.erp_telecom.demo;

import com.atharva.erp_telecom.documents.PdfText;
import com.atharva.erp_telecom.usage.UsageCorrectionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Invoices and credit notes for the screens. Mail is off here, as it is without settings. */
class DocumentPagesIntegrationTest extends DemoIntegrationTestBase {

    @Autowired UsageCorrectionService corrections;

    private ResultActions open(String user, String url) throws Exception {
        return mvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, bearer(user)));
    }

    private String firstInvoiceOf(String customer) {
        return jdbc.queryForObject("SELECT MIN(invoice_number) FROM invoice WHERE customer_name = ?", String.class, customer);
    }

    @Test
    void theListShowsWhatIsOpen() throws Exception {
        open("agent", "/invoices").andExpect(status().isOk()).andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.invoices[0].invoiceNumber").value(
                        jdbc.queryForObject("SELECT invoice_number FROM invoice ORDER BY invoice_id DESC LIMIT 1", String.class)));
        open("auditor", "/invoices?search=traders&size=1&page=1").andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.invoices.length()").value(1))
                .andExpect(jsonPath("$.invoices[0].invoiceNumber").value(firstInvoiceOf("Example Traders Pvt Ltd")))
                .andExpect(jsonPath("$.invoices[0].customerName").value("Example Traders Pvt Ltd"))
                .andExpect(jsonPath("$.invoices[0].totalAmount").value(2194.56))
                .andExpect(jsonPath("$.invoices[0].paid").value(1000.00))
                .andExpect(jsonPath("$.invoices[0].open").value(1194.56))
                .andExpect(jsonPath("$.invoices[0].status").value("POSTED"))
                .andExpect(jsonPath("$.invoices[0].mail").value("OFF"));
        // Asha has paid the first of her two invoices.
        open("finance", "/invoices?search=asha&onlyOpen=true").andExpect(jsonPath("$.total").value(1));
        Long account = jdbc.queryForObject("SELECT MIN(finance_profile_id) FROM invoice", Long.class);
        open("finance", "/invoices?billingAccountId=" + account).andExpect(jsonPath("$.total").value(2));
        open("finance", "/invoices?search=%25").andExpect(jsonPath("$.total").value(0));
        open("finance", "/invoices?size=101").andExpect(status().isBadRequest());
    }

    @Test
    void oneInvoiceWithItsLinesAndCreditNotes() throws Exception {
        String number = jdbc.queryForObject("SELECT MAX(invoice_number) FROM invoice WHERE customer_name = 'Asha Rao'", String.class);
        String note = corrections.cancel("DEMO-SWITCH", "M2-SMS-1", 1, "Test", "finance").creditNoteNumber();
        open("auditor", "/invoices/" + number).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoice.credited").value(2.95))
                .andExpect(jsonPath("$.seller.gstin").value("27AAAAA0000A1Z2"))
                .andExpect(jsonPath("$.customer.name").value("Asha Rao"))
                .andExpect(jsonPath("$.lines.length()").value(4))
                .andExpect(jsonPath("$.lines[0].feeType").value("MONTHLY"))
                .andExpect(jsonPath("$.lines[0].records").value(nullValue()))
                .andExpect(jsonPath("$.lines[1].usageType").value("VOICE"))
                .andExpect(jsonPath("$.lines[1].records").value(3))
                .andExpect(jsonPath("$.creditNotes[0].creditNoteNumber").value(note))
                .andExpect(jsonPath("$.mail.status").value("OFF"));
        open("agent", "/credit-notes?search=" + number).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.creditNotes[0].totalAmount").value(2.95));
        open("agent", "/credit-notes/" + note).andExpect(status().isOk())
                .andExpect(jsonPath("$.creditNote.invoiceNumber").value(number)).andExpect(jsonPath("$.mail.status").value("OFF"));
        open("agent", "/credit-notes/" + note + "/pdf").andExpect(status().isOk());
        open("agent", "/invoices/NOPE").andExpect(status().isNotFound());
        open("agent", "/invoices/NOPE/pdf").andExpect(status().isNotFound());
        open("agent", "/credit-notes/" + number).andExpect(status().isNotFound());
    }

    @Test
    void theDownload() throws Exception {
        String number = firstInvoiceOf("Asha Rao");
        byte[] pdf = open("agent", "/invoices/" + number + "/pdf").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString(number + ".pdf")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(PdfText.of(pdf)).contains(number, "Asha Rao");
    }

    @Test
    void whoMayDoWhat() throws Exception {
        String url = "/invoices/" + firstInvoiceOf("Asha Rao") + "/mail";
        for (String user : new String[]{"agent", "auditor"}) {
            mvc.perform(post(url).header(HttpHeaders.AUTHORIZATION, bearer(user))).andExpect(status().isForbidden());
        }
        mvc.perform(post(url).header(HttpHeaders.AUTHORIZATION, bearer("finance"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("switched off")));
        mvc.perform(get("/invoices")).andExpect(status().isUnauthorized());
        mvc.perform(post("/users/register").contentType("application/json").content("""
                        {"userName": "visitor2", "password": "photon-demo", "userFirstName": "Vi", "userLastName": "Sitor"}"""))
                .andExpect(status().isCreated());
        open("visitor2", "/invoices").andExpect(status().isForbidden());
    }
}
