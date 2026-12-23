package com.atharva.erp_telecom.billing;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 6 step 2: billing accounts over HTTP. Customer 1 and its account 11 come from the seed. */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
@WithMockUser(roles = "AGENT")
class BillingAccountIntegrationTest {

    private static final String BUSINESS = """
            {"companyCode": "PHOTON_MH", "currencyCode": "INR", "billCycleDay": 15, "paymentTermDays": 30,
             "stateCode": "29", "gstin": "29abcde1234f1zw"}""";
    private static final String CONSUMER = """
            {"companyCode": "PHOTON_MH", "currencyCode": "INR", "billCycleDay": 1, "paymentTermDays": 0, "stateCode": "27"}""";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired BillingAccountRepository accounts;

    @BeforeAll
    void upgradeTheSeededDatabase() throws Exception {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
        jdbc.update("INSERT INTO companies (company_code, company_name, state_code, currency_code, parent, created_on, updated_on) "
                + "VALUES ('PHOTON_OLD', 'Old state code', 'MH', 'INR', false, NOW(), NOW())");
    }

    private ResultActions create(int customerId, String body) throws Exception {
        return mvc.perform(post("/customers/" + customerId + "/billing-accounts")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions update(int id, String body) throws Exception {
        return mvc.perform(patch("/billing-accounts/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int created(String body) throws Exception {
        return JsonPath.read(create(1, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private void refused(ResultActions call, String message) throws Exception {
        call.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(startsWith(message)));
    }

    private String accountCode(int id) {
        return jdbc.queryForObject("SELECT c.account_code FROM finance_profile f JOIN chart_of_accounts c "
                + "ON c.id = f.control_account_id WHERE f.finance_profile_id = ?", String.class, id);
    }

    @Test
    void aBusinessAccountIsCreatedAndReadBack() throws Exception {
        int id = created(BUSINESS);
        mvc.perform(get("/billing-accounts/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(startsWith("BA-PHOTON_MH-")))
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.billCycleDay").value(15))
                .andExpect(jsonPath("$.paymentTermDays").value(30))
                .andExpect(jsonPath("$.gstin").value("29ABCDE1234F1ZW"))
                .andExpect(jsonPath("$.active").value(true));
        assertThat(accountCode(id)).isEqualTo("1100");
        // The bill run picks the account up without anything else being set.
        assertThat(accounts.findActiveBillingAccounts()).anyMatch(a -> a.getFinanceProfileId() == id);
    }

    @Test
    void aCustomerCanHaveSeveralAccounts() throws Exception {
        int first = created(CONSUMER);
        int second = created(CONSUMER);
        mvc.perform(get("/customers/1/billing-accounts")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 11)]").exists())
                .andExpect(jsonPath("$[?(@.id == " + first + ")]").exists())
                .andExpect(jsonPath("$[?(@.id == " + second + ")]").exists());
        create(999999, CONSUMER).andExpect(status().isNotFound());
        mvc.perform(get("/customers/999999/billing-accounts")).andExpect(status().isNotFound());
    }

    @Test
    void theCompanyMustBeAbleToBill() throws Exception {
        refused(create(1, CONSUMER.replace("PHOTON_MH", "NOBODY")), "Company NOBODY does not exist");
        refused(create(1, CONSUMER.replace("PHOTON_MH", "PHOTON_OLD")), "Company PHOTON_OLD has no GST state code");
        refused(create(1, CONSUMER.replace("INR", "USD")), "currencyCode must be INR");
    }

    @Test
    void badFieldsAreNamed() throws Exception {
        create(1, "{\"billCycleDay\": 32, \"paymentTermDays\": -1}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.billCycleDay").exists())
                .andExpect(jsonPath("$.fieldErrors.paymentTermDays").exists())
                .andExpect(jsonPath("$.fieldErrors.companyCode").exists())
                .andExpect(jsonPath("$.fieldErrors.currencyCode").exists())
                .andExpect(jsonPath("$.fieldErrors.stateCode").exists());
    }

    @Test
    void theGstinMustBeValidAndFromTheSameState() throws Exception {
        refused(create(1, CONSUMER.replace("\"27\"", "\"MH\"")), "stateCode MH is not a GST state code");
        refused(create(1, BUSINESS.replace("1zw", "1zx")), "gstin 29ABCDE1234F1ZX is not valid");
        refused(create(1, BUSINESS.replace("\"29\"", "\"27\"")), "gstin 29ABCDE1234F1ZW belongs to state 29");
    }

    @Test
    void paymentDaysAndGstDetailsCanChange() throws Exception {
        int id = created(BUSINESS);
        update(id, "{\"paymentTermDays\": 45}").andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentTermDays").value(45))
                .andExpect(jsonPath("$.gstin").value("29ABCDE1234F1ZW"));
        refused(update(id, "{\"stateCode\": \"27\"}"), "gstin 29ABCDE1234F1ZW belongs to state 29");
        update(id, "{\"stateCode\": \"27\", \"gstin\": \"27ABCDE1234F1Z0\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.stateCode").value("27"));
        update(id, "{\"gstin\": \"\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.gstin").isEmpty())
                .andExpect(jsonPath("$.stateCode").value("27"));
    }

    @Test
    void companyCurrencyAndBillDayAreFixed() throws Exception {
        int id = created(CONSUMER);
        refused(update(id, "{\"billCycleDay\": 5, \"paymentTermDays\": 60}"), "billCycleDay cannot change");
        refused(update(id, "{\"companyCode\": \"PHOTON_OLD\"}"), "companyCode cannot change");
        refused(update(id, "{\"currencyCode\": \"USD\"}"), "currencyCode cannot change");
        // Sending the current value is not a change, so a client can send the whole account back.
        update(id, "{\"billCycleDay\": 1, \"companyCode\": \"PHOTON_MH\", \"currencyCode\": \"INR\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentTermDays").value(0));
    }

    @Test
    void aSupplierProfileIsNotABillingAccount() throws Exception {
        jdbc.update("INSERT INTO finance_profile (finance_profile_id, business_entity_id, profile_type, profile_code, "
                + "control_account_id, created_on, modified_on) VALUES (5000, 1, 'AP', 'AP-1', 1, NOW(), NOW())");
        mvc.perform(get("/billing-accounts/5000")).andExpect(status().isNotFound());
        update(5000, "{}").andExpect(status().isNotFound());
        mvc.perform(get("/customers/1/billing-accounts")).andExpect(jsonPath("$[?(@.id == 5000)]").doesNotExist());
    }

    @Test
    void theUpgradeScriptMovesTheDemoAccountToReceivables() {
        assertThat(accountCode(11)).isEqualTo("1100");
    }

    @Test
    @WithMockUser(roles = "USER")
    void aPlainUserHasNoAccess() throws Exception {
        create(1, CONSUMER).andExpect(status().isForbidden());
        mvc.perform(get("/billing-accounts/11")).andExpect(status().isForbidden());
    }
}
