package com.atharva.erp_telecom.salesorder;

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

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 6 step 3: products and their plans over HTTP. Product 1 and its plan 1 come from the seed. */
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
@WithMockUser(roles = "ADMIN")
class ProductIntegrationTest {

    private static final String PLAN = """
            {"planType": "POSTPAID", "recurringCharge": 499, "billingCycle": "MONTHLY", "currency": "INR", "defaultPlan": true}""";
    private static final String SECOND_PLAN = PLAN.replace("499", "699.50").replace("true", "false");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void moveTheIdCountersPastTheSeed() throws Exception {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
    }

    private static String product(String code, String... plans) {
        return "{\"productCode\": \"" + code + "\", \"productName\": \"Fibre 100\", \"productCategory\": \"INTERNET\", "
                + "\"chargePlans\": [" + String.join(",", plans) + "]}";
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post("/products").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions update(int id, String body) throws Exception {
        return mvc.perform(patch("/products/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int created(String body) throws Exception {
        return JsonPath.read(create(body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.productId");
    }

    private void refused(ResultActions call, String message) throws Exception {
        call.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(startsWith(message)));
    }

    @Test
    void aProductIsCreatedWithItsPlansAndReadBack() throws Exception {
        int id = created(product("FIBRE_A", PLAN, SECOND_PLAN));
        mvc.perform(get("/products/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.productCode").value("FIBRE_A"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.chargePlans.length()").value(2))
                .andExpect(jsonPath("$.chargePlans[?(@.defaultPlan == true)].recurringCharge").value(499.0))
                .andExpect(jsonPath("$.chargePlans[?(@.defaultPlan == false)].recurringCharge").value(699.5))
                .andExpect(jsonPath("$.chargePlans[0].oneOffCharge").value(0.0));
        mvc.perform(get("/products")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.productId == 1)].chargePlans[0].chargePlanId").value(1))
                .andExpect(jsonPath("$[?(@.productId == " + id + ")]").value(org.hamcrest.Matchers.hasSize(1)));
        mvc.perform(get("/products/999999")).andExpect(status().isNotFound());
    }

    @Test
    void exactlyOnePlanIsTheDefault() throws Exception {
        refused(create(product("FIBRE_B", SECOND_PLAN)), "Exactly one charge plan");
        refused(create(product("FIBRE_B", PLAN, PLAN)), "Exactly one charge plan");
        create(product("FIBRE_B")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.chargePlans").exists());
    }

    @Test
    void aPlanMustBeBillable() throws Exception {
        refused(create(product("FIBRE_C", PLAN.replace("POSTPAID", "PREPAID"))), "PREPAID plans are not supported yet");
        refused(create(product("FIBRE_C", PLAN.replace("INR", "USD"))), "No company bills in currency USD");
        refused(create(product("FIBRE_C", PLAN.replace("MONTHLY", "YEARLY"))),
                "A plan with a recurringCharge must have billingCycle MONTHLY");
        created(product("FIBRE_YEARLY", PLAN.replace("499", "0").replace("MONTHLY", "YEARLY")));   // no fee, nothing to bill
        create(product("FIBRE_C", PLAN.replace("499", "-1"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['chargePlans[0].recurringCharge']").exists());
        create(product("FIBRE_C", PLAN.replace("499", "4.999"))).andExpect(status().isBadRequest());
        create(product("FIBRE_C", "null")).andExpect(status().isBadRequest());
    }

    @Test
    void aCallerCannotOverwriteAnExistingProductOrPlan() throws Exception {
        String body = product("FIBRE_D", PLAN.replaceFirst("\\{", "{\"chargePlanId\": 1, "))
                .replaceFirst("\\{", "{\"productId\": 1, ");
        int id = created(body);
        mvc.perform(get("/products/1")).andExpect(jsonPath("$.productCode").value("POSTPAID_499"))
                .andExpect(jsonPath("$.chargePlans[0].chargePlanId").value(1));
        mvc.perform(get("/products/" + id)).andExpect(jsonPath("$.productCode").value("FIBRE_D"));
    }

    @Test
    void aProductCodeIsUsedOnce() throws Exception {
        create(product("POSTPAID_499", PLAN)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Product code POSTPAID_499 is already used"));
        int id = created(product("FIBRE_E", PLAN));
        update(id, "{\"productCode\": \"POSTPAID_499\"}").andExpect(status().isConflict());
        mvc.perform(get("/products/" + id)).andExpect(jsonPath("$.productCode").value("FIBRE_E"));
    }

    @Test
    void aProductIsDeactivatedNotDeleted() throws Exception {
        int id = created(product("FIBRE_F", PLAN));
        update(id, "{\"active\": false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.productName").value("Fibre 100"))
                .andExpect(jsonPath("$.chargePlans.length()").value(1));
        update(id, "{\"productName\": \" \"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.productName").exists());
        update(id, "{\"active\": true, \"productName\": \"Fibre 200\"}").andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.productName").value("Fibre 200"));
        mvc.perform(delete("/products/" + id)).andExpect(status().isMethodNotAllowed());
        update(999999, "{}").andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "AGENT")
    void anAgentCanReadButNotChangeProducts() throws Exception {
        mvc.perform(get("/products/1")).andExpect(status().isOk());
        create(product("FIBRE_G", PLAN)).andExpect(status().isForbidden());
        update(1, "{\"active\": false}").andExpect(status().isForbidden());
    }
}
