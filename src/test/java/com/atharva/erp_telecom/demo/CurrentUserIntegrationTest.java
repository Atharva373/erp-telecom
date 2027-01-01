package com.atharva.erp_telecom.demo;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /users/me: what the screens need right after the login. */
class CurrentUserIntegrationTest extends DemoIntegrationTestBase {

    @Test
    void financeSeesItsRoleAndTheCompaniesWithoutTheRightToTheirDetails() throws Exception {
        String finance = bearer("finance");
        mvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, finance)).andExpect(status().isOk())
                .andExpect(jsonPath("$.userName").value("finance"))
                .andExpect(jsonPath("$.firstName").isNotEmpty())
                .andExpect(jsonPath("$.lastName").isNotEmpty())
                .andExpect(jsonPath("$.roles[0]").value("ROLE_FINANCE"))
                .andExpect(jsonPath("$.companies.length()").value(1))
                .andExpect(jsonPath("$.companies[0].companyCode").value(DemoBase.COMPANY))
                .andExpect(jsonPath("$.companies[0].companyName").value("Photon Networks LLP - Maharashtra"))
                .andExpect(jsonPath("$.companies[0].currencyCode").value("INR"))
                .andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(get("/companies").header(HttpHeaders.AUTHORIZATION, finance)).andExpect(status().isForbidden());
    }

    @Test
    void someoneWhoOnlyRegisteredSeesNoCompanies() throws Exception {
        mvc.perform(post("/users/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"userName": "visitor", "password": "photon-demo", "userFirstName": "Vi", "userLastName": "Sitor"}"""))
                .andExpect(status().isCreated());
        mvc.perform(get("/users/me").header(HttpHeaders.AUTHORIZATION, bearer("visitor"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ROLE_USER"))
                .andExpect(jsonPath("$.companies").isEmpty());
    }

    @Test
    void withoutALoginThereIsNoAnswer() throws Exception {
        mvc.perform(get("/users/me")).andExpect(status().isUnauthorized());
    }
}
