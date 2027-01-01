package com.atharva.erp_telecom.demo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 14: a mistake in the setup data is answered with what is wrong (400, 404 or 409), never with a 500. */
class WrongInputIntegrationTest extends DemoIntegrationTestBase {

    private static final String PERIODS = "/config/finance/accounting/posting-periods";
    private static final String RULES = "/config/finance/accounting/posting-rules";
    private static final String CURRENCIES = "/masterdata/finance/accounting/currencies";
    private static final String POLICIES = "/masterdata/finance/accounting/posting-period-policy";

    private String admin;

    @BeforeEach
    void logIn() throws Exception {
        admin = bearer("admin");
    }

    private ResultActions send(String method, String url, String body) throws Exception {
        var request = request(HttpMethod.valueOf(method), url).header(HttpHeaders.AUTHORIZATION, admin);
        return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void refused(int expected, String message, String method, String url, String body) throws Exception {
        send(method, url, body).andExpect(status().is(expected)).andExpect(jsonPath("$.message", containsString(message)));
    }

    private static String company(String code, String more) {
        return "{\"companyCode\": \"%s\", \"companyName\": \"Test\", \"currencyCode\": \"INR\"%s}".formatted(code, more);
    }

    private static String period(String company, int year, int number) {
        return """
                {"companyCode": "%s", "fiscalYear": %d, "postingPeriod": %d,
                 "periodStart": "%2$d-01-01T00:00:00", "periodEnd": "%2$d-01-31T23:59:59"}""".formatted(company, year, number);
    }

    private static String tax(String code, int cgst, int sgst, int igst) {
        return """
                {"taxCode": "%s", "taxName": "Test", "cgstPercentage": %d, "sgstPercentage": %d, "igstPercentage": %d}"""
                .formatted(code, cgst, sgst, igst);
    }

    @Test
    void aNewUserNeedsAName() throws Exception {
        send("POST", "/users/register", "{\"username\": \"nameless\", \"password\": \"secret\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.userFirstName").exists())
                .andExpect(jsonPath("$.fieldErrors.userLastName").exists());
    }

    @Test
    void companies() throws Exception {
        long before = count("companies");
        refused(409, "PHOTON_MH already exists", "POST", "/companies/create", company("PHOTON_MH", ""));
        refused(400, "are required", "POST", "/companies/create", "{\"companyCode\": \"C1\"}");
        refused(404, "999 not found", "POST", "/companies/create", company("C1", ", \"parentCompanyId\": 999"));
        refused(400, "wrong type", "POST", "/companies/create", company("C1", ", \"fiscalYearStartMonth\": \"April\""));
        refused(400, "must be a list", "POST", "/companies/create?bulk=true", company("C1", ""));
        refused(400, "bulk=true", "POST", "/companies/create", "[" + company("C1", "") + "]");
        refused(400, "capital letters", "POST", "/companies/create", company("C1", ", \"documentPrefix\": \"M/\""));
        // MHC would clash with the credit notes of MH.
        refused(400, "the third not a C", "POST", "/companies/create", company("C1", ", \"documentPrefix\": \"MHC\""));
        refused(409, "already uses", "POST", "/companies/create", company("C1", ", \"documentPrefix\": \"MH\""));
        refused(400, "not a valid GSTIN of state 29", "POST", "/companies/create",
                company("C1", ", \"stateCode\": \"29\", \"gstNumber\": \"27AAAAA0000A1Z2\""));
        refused(400, "not a valid GSTIN", "PATCH", "/companies/1", "{\"gstNumber\": \"27AAAAA0000A1Z3\"}");
        refused(409, "cannot change", "PATCH", "/companies/1", "{\"documentPrefix\": \"MX\"}");
        // All or none: the second company is wrong, so the first is not saved either.
        refused(409, "already exists", "POST", "/companies/create?bulk=true",
                "[" + company("C1", "") + ", " + company("PHOTON_MH", "") + "]");
        refused(404, "999 not found", "GET", "/companies/999", null);
        refused(409, "still uses", "DELETE", "/companies/1", null);
        assertThat(count("companies")).isEqualTo(before);
    }

    @Test
    void aCompanyWithACompanyBelowIt() throws Exception {
        send("POST", "/companies/create", company("PHOTON_SUB", ", \"parentCompanyId\": 1")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentCompanyId").value(1));
        send("GET", "/companies/1", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.childCompanies[0].companyCode").value("PHOTON_SUB"));
        send("GET", "/companies", null).andExpect(status().isOk());
        send("POST", PERIODS, period("PHOTON_MH", 2050, 1)).andExpect(status().isCreated());

        Long sub = jdbc.queryForObject("SELECT company_id FROM companies WHERE company_code = 'PHOTON_SUB'", Long.class);
        refused(400, "its own parent", "PATCH", "/companies/1", "{\"parentCompanyId\": 1}");
        refused(400, "its own parent", "PATCH", "/companies/1", "{\"parentCompanyId\": %d}".formatted(sub));
        refused(409, "still uses", "DELETE", "/companies/1", null);
        send("PATCH", "/companies/" + sub, "{\"documentPrefix\": \"SUB\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.documentPrefix").value("SUB"));
        send("DELETE", "/companies/" + sub, null).andExpect(status().isOk());
        send("GET", "/companies/1", null).andExpect(jsonPath("$.childCompanies").isEmpty());
    }

    @Test
    void postingPeriods() throws Exception {
        refused(404, "NOPE not found", "POST", PERIODS, period("NOPE", 2051, 1));
        send("POST", PERIODS, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.length()").value(5));
        refused(400, "Validation failed", "POST", PERIODS, period("PHOTON_MH", 2051, 14));
        send("POST", PERIODS, period("PHOTON_MH", 2051, 1)).andExpect(status().isCreated());
        refused(409, "already exists", "POST", PERIODS, period("PHOTON_MH", 2051, 1));

        Long id = jdbc.queryForObject("SELECT id FROM posting_periods WHERE fiscal_year = 2051", Long.class);
        refused(409, "Only CLOSED", "POST", PERIODS + "/" + id + "/lock", null);
        send("POST", PERIODS + "/" + id + "/close", null).andExpect(status().isOk());
        refused(409, "Only OPEN", "POST", PERIODS + "/" + id + "/close", null);
        send("GET", PERIODS + "?companyCode=PHOTON_MH&fiscalYear=2051", null).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].closedBy").value("admin"));
        send("POST", PERIODS + "/" + id + "/lock", null).andExpect(status().isOk());
        refused(409, "LOCKED", "POST", PERIODS + "/" + id + "/open", null);
        refused(404, "99999 not found", "POST", PERIODS + "/99999/close", null);
    }

    @Test
    void periodPoliciesAndPostingRules() throws Exception {
        refused(404, "NOPE", "GET", POLICIES + "/active?companyCode=NOPE&date=2027-01-01", null);
        refused(404, "NOPE not found", "POST", POLICIES, "{\"companyCode\": \"NOPE\", \"effectiveFrom\": \"2027-01-01\"}");
        refused(400, "companyCode and lines are required", "POST", RULES, "{}");
        refused(404, "not found", "DELETE", RULES + "/99999", null);
    }

    @Test
    void currencies() throws Exception {
        String dollar = "{\"currencyCode\": \"USD\", \"currencyName\": \"Dollar\", \"decimalPlaces\": 2}";
        refused(409, "USD already exists", "POST", CURRENCIES, "[" + dollar + ", " + dollar + "]");
        assertThat(count("currencies")).isZero();
        send("POST", CURRENCIES, "[" + dollar + "]").andExpect(status().isCreated());
        refused(409, "USD already exists", "POST", CURRENCIES, "[" + dollar + "]");
    }

    @Test
    void taxes() throws Exception {
        refused(400, "are required", "POST", "/taxes", "{\"taxCode\": \"GST_5\"}");
        refused(400, "must be equal", "POST", "/taxes", tax("GST_5", 2, 3, 5));
        refused(400, "must be equal", "POST", "/taxes", tax("GST_5", 2, 2, 5));
        refused(409, "GST_STANDARD already exists", "POST", "/taxes", tax("GST_STANDARD", 9, 9, 18));
        refused(400, "must be equal", "PATCH", "/taxes/1", "{\"igstPercentage\": 28}");
        send("POST", "/taxes", tax("GST_28", 14, 14, 28)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalTaxPercentage").value(28));
        send("GET", "/taxes", null).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.taxCode == 'GST_STANDARD')].igstPercentage", hasItem(18.0)))
                .andExpect(jsonPath("$[?(@.taxCode == 'GST_STANDARD')].totalTaxPercentage", hasItem(18.0)));
    }
}
