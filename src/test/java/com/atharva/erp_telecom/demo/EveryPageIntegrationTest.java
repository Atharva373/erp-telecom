package com.atharva.erp_telecom.demo;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Opens every page of the API that only reads, as its own description lists them, on the data of the demo. A page that
 * reads a row after its transaction has ended fails here and not at a visitor.
 */
class EveryPageIntegrationTest extends DemoIntegrationTestBase {

    private static final Map<String, String> IN_THE_PATH = Map.of("paymentNumber", "PAY-PHOTON_MH-000001", "creditNoteNumber", "NONE", "accountCode", "1010", "code", "INR");

    @Test
    void noPageThatReadsFails() throws Exception {
        String admin = bearer("admin");
        String api = mvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        Map<String, Map<String, Object>> paths = JsonPath.read(api, "$.paths");
        // The number holds the financial year, and the demo counts its dates back from today.
        String invoice = jdbc.queryForObject("SELECT MIN(invoice_number) FROM invoice", String.class);
        Map<String, Integer> answers = new TreeMap<>();
        for (var path : paths.entrySet()) {
            if (!path.getValue().containsKey("get")) {
                continue;
            }
            String url = path.getKey().replace("{invoiceNumber}", invoice);
            for (var value : IN_THE_PATH.entrySet()) {
                url = url.replace("{" + value.getKey() + "}", value.getValue());
            }
            MockHttpServletRequestBuilder request = get(url.replaceAll("\\{\\w+}", "1")).header(HttpHeaders.AUTHORIZATION, admin);
            List<Map<String, Object>> parameters = JsonPath.read(Map.of("get", path.getValue().get("get")), "$..parameters[?(@.in == 'query')]");
            for (var parameter : parameters) {
                if (Boolean.TRUE.equals(parameter.get("required"))) {
                    request.param((String) parameter.get("name"), value((String) parameter.get("name")));
                }
            }
            answers.put(path.getKey(), mvc.perform(request).andReturn().getResponse().getStatus());
        }
        assertThat(answers).hasSizeGreaterThan(30);
        assertThat(answers).allSatisfy((page, status) -> assertThat(status).as(page).isIn(200, 404));
        assertThat(answers.entrySet().stream().filter(a -> a.getValue() == 404).map(Map.Entry::getKey))
                .as("the demo has no credit note and no list of currencies")
                .containsExactly("/credit-notes/{creditNoteNumber}", "/credit-notes/{creditNoteNumber}/pdf",
                        "/dev/billing/credit-notes/{creditNoteNumber}", "/masterdata/finance/accounting/currencies/{code}");
    }

    private static String value(String parameter) {
        return switch (parameter) {
            case "companyCode" -> DemoBase.COMPANY;
            case "from", "to", "asOf", "date", "postingDate" -> LocalDate.now().toString();
            case "sourceSystem" -> "DEMO-SWITCH";
            case "eventId" -> "M1-CALL-1";
            case "usageType" -> "VOICE";
            default -> "1";
        };
    }

    @Test
    void aPostingPeriodCanBeMadeAndClosed() throws Exception {
        String admin = bearer("admin");
        String answer = mvc.perform(post("/config/finance/accounting/posting-periods").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"companyCode": "PHOTON_MH", "fiscalYear": 2040, "postingPeriod": 1, "status": "OPEN",
                                 "periodStart": "2040-01-01T00:00:00", "periodEnd": "2040-01-31T23:59:59"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        Integer id = JsonPath.read(answer, "$.id");
        mvc.perform(post("/config/finance/accounting/posting-periods/" + id + "/close").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
    }
}
