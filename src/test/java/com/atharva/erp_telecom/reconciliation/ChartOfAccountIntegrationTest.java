package com.atharva.erp_telecom.reconciliation;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 9 step 1: an account that has journals keeps its number and type. */
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
class ChartOfAccountIntegrationTest extends ReconciliationTestBase {

    private static final String ACCOUNTS = "/config/finance/accounting/chart-of-accounts";

    @Autowired MockMvc mvc;

    private Long idOf(String code) {
        return jdbc.queryForObject("SELECT id FROM chart_of_accounts WHERE account_code = ?", Long.class, code);
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post(ACCOUNTS).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions change(String code, String body) throws Exception {
        return mvc.perform(patch(ACCOUNTS + "/" + idOf(code)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void moveIdsPastTheSeed() {
        jdbc.queryForObject("SELECT setval(pg_get_serial_sequence('chart_of_accounts', 'id'), 1000)", Long.class);
    }

    @Test
    void anAccountWithJournalsKeepsItsNumberAndType() throws Exception {
        change("4100", "{\"accountCode\": \"4111\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("4100 has journals")));
        change("4100", "{\"category\": \"LIABILITY\"}").andExpect(status().isConflict());
        change("4100", "{\"normalBalance\": \"DEBIT\"}").andExpect(status().isConflict());
        mvc.perform(delete(ACCOUNTS + "/" + idOf("4100"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("inactive")));
        assertThat(idOf("4100")).isEqualTo(2);
    }

    @Test
    void nameAndActiveCanChangeAndTheRestStays() throws Exception {
        change("1150", "{\"accountName\": \"Usage not invoiced yet\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.accountName").value("Usage not invoiced yet"))
                .andExpect(jsonPath("$.category").value("ASSET")).andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.manualPosting").value(false));
        // Sending the present number and type again is no change
        change("1150", "{\"accountCode\": \"1150\", \"category\": \"ASSET\", \"active\": false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
        change("1150", "{\"active\": true}").andExpect(status().isOk());
    }

    @Test
    void anAccountWithoutJournalsCanBeChangedAndDeleted() throws Exception {
        moveIdsPastTheSeed();
        create("{\"accountCode\": \"5200\", \"accountName\": \"Salaries\", \"category\": \"EXPENSE\", \"manualPosting\": true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.normalBalance").value("DEBIT"))
                .andExpect(jsonPath("$.active").value(true)).andExpect(jsonPath("$.manualPosting").value(true));
        change("5200", "{\"accountCode\": \"5210\"}").andExpect(status().isOk());
        change("5210", "{\"accountCode\": \"5100\"}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Account 5100 already exists"));
        mvc.perform(delete(ACCOUNTS + "/" + idOf("5210"))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chart_of_accounts WHERE account_code LIKE '52%'", Long.class)).isZero();
    }

    @Test
    void wrongRequestsAreRefusedWithAReason() throws Exception {
        create("{\"accountCode\": \"4100\", \"accountName\": \"Again\", \"category\": \"REVENUE\"}").andExpect(status().isConflict());
        create("{\"accountCode\": \"5300\"}").andExpect(status().isBadRequest());
        mvc.perform(delete(ACCOUNTS + "/" + idOf("4300"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("posting rule")));
        mvc.perform(get(ACCOUNTS + "/999")).andExpect(status().isNotFound());
    }

    @Test
    void theFinancialYearStartsInAprilUnlessTheCompanySaysOtherwise() throws Exception {
        mvc.perform(get("/companies/1")).andExpect(status().isOk()).andExpect(jsonPath("$.fiscalYearStartMonth").value(4));
        mvc.perform(patch("/companies/1").contentType(MediaType.APPLICATION_JSON).content("{\"fiscalYearStartMonth\": 13}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/companies/1").contentType(MediaType.APPLICATION_JSON).content("{\"fiscalYearStartMonth\": 1}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fiscalYearStartMonth").value(1));
        jdbc.update("UPDATE companies SET fiscal_year_start_month = 4");
    }

    @Test
    void theAuditorRoleExists() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE role_name = 'ROLE_AUDITOR'", Long.class)).isEqualTo(1);
    }
}
