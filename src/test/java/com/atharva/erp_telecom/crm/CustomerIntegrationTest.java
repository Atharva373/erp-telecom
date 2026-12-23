package com.atharva.erp_telecom.crm;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 6 step 1: customers over HTTP, on a database that already holds seeded rows with fixed ids. */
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
class CustomerIntegrationTest {

    private static final String PERSON = """
            {"type": "INDIVIDUAL", "firstName": " Asha ", "lastName": "Rao", "email": "asha@example.com",
             "phone": "919800000002", "addressLine1": "12 MG Road", "stateCode": "29"}""";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void moveTheIdCountersPastTheSeed() throws Exception {
        String script = Files.readString(Path.of("docs/demo/slice6-upgrade.sql"));
        jdbc.execute(script);
        long customers = next("business_entity_seq");
        long accounts = next("finance_profile_seq");
        long products = next("product_product_id_seq");
        jdbc.execute(script);   // a second run moves nothing
        assertThat(next("business_entity_seq")).isEqualTo(customers);
        assertThat(next("finance_profile_seq")).isEqualTo(accounts);
        assertThat(next("product_product_id_seq")).isEqualTo(products);
        assertThat(products).isGreaterThan(max("product", "product_id"));
        // A value of n stands for the ids n-49 to n.
        assertThat(customers - 49).isGreaterThan(max("business_entity", "business_entity_id"));
        assertThat(accounts - 49).isGreaterThan(max("finance_profile", "finance_profile_id"));
    }

    /** The value the next nextval() would give, without using it up. */
    private long next(String sequence) {
        return jdbc.queryForObject("SELECT s.last_value + CASE WHEN s.is_called THEN p.seqincrement ELSE 0 END FROM "
                + sequence + " s, pg_sequence p WHERE p.seqrelid = '" + sequence + "'::regclass", Long.class);
    }

    private long max(String table, String column) {
        return jdbc.queryForObject("SELECT MAX(" + column + ") FROM " + table, Long.class);
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post("/customers").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions update(int id, String body) throws Exception {
        return mvc.perform(patch("/customers/" + id).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int idOf(ResultActions created) throws Exception {
        return JsonPath.read(created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    @Test
    void aPersonIsCreatedAndReadBack() throws Exception {
        int id = idOf(create(PERSON));
        mvc.perform(get("/customers/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.phone").value("919800000002"))
                .andExpect(jsonPath("$.stateCode").value("29"))
                .andExpect(jsonPath("$.createdOn").exists());
    }

    @Test
    void theNamesACustomerNeedsDependOnItsType() throws Exception {
        create("{\"type\": \"INDIVIDUAL\", \"firstName\": \"Asha\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("An INDIVIDUAL customer needs a firstName and a lastName"));
        create("{\"type\": \"ENTERPRISE\", \"firstName\": \"Asha\", \"lastName\": \"Rao\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("An ENTERPRISE customer needs a legalName"));
        create("{\"type\": \"ENTERPRISE\", \"legalName\": \"Kaveri Textiles LLP\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Kaveri Textiles LLP"));
    }

    @Test
    void badFieldsAreNamed() throws Exception {
        create("{\"firstName\": \"Asha\", \"lastName\": \"Rao\", \"email\": \"asha\", \"phone\": \"+91 98\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.type").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.phone").exists());
        create(PERSON.replace("\"29\"", "\"KA\"")).andExpect(status().isBadRequest());
    }

    @Test
    void theRequestCannotChooseAnIdOrStoreAGovernmentId() throws Exception {
        String seeded = jdbc.queryForObject("SELECT first_name FROM business_entity WHERE business_entity_id = 1", String.class);
        int id = idOf(create(PERSON.replace("{\"type\"",
                "{\"id\": 1, \"businessEntityId\": 1, \"governmentId\": \"ABCDE1234F\", \"type\"")));
        assertThat(id).isNotEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT first_name FROM business_entity WHERE business_entity_id = 1", String.class))
                .isEqualTo(seeded);
        assertThat(jdbc.queryForObject("SELECT government_id FROM business_entity WHERE business_entity_id = ?", String.class, id))
                .isNull();
    }

    @Test
    void anUpdateChangesOnlyTheFieldsSent() throws Exception {
        int id = idOf(create(PERSON));
        update(id, "{\"email\": \"rao@example.com\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("rao@example.com"))
                .andExpect(jsonPath("$.name").value("Asha Rao"))
                .andExpect(jsonPath("$.stateCode").value("29"));
        update(id, "{\"lastName\": \" \"}").andExpect(status().isBadRequest());
        mvc.perform(get("/customers/" + id)).andExpect(jsonPath("$.lastName").value("Rao"));
        update(999999, "{}").andExpect(status().isNotFound());
        mvc.perform(get("/customers/999999")).andExpect(status().isNotFound());
    }

    @Test
    void searchLooksInNameAndEmailAndIsPaged() throws Exception {
        create(PERSON.replace("Rao", "Zutshi").replace("asha@", "z_1@"));
        create(PERSON.replace("Rao", "Zutshi").replace("asha@", "zz1@"));
        mvc.perform(get("/customers").param("search", "asha zut").param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.customers.length()").value(1))
                .andExpect(jsonPath("$.customers[0].email").value("zz1@example.com"));
        mvc.perform(get("/customers").param("search", "Z_1")).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/customers").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "USER")
    void aPlainUserHasNoAccess() throws Exception {
        create(PERSON).andExpect(status().isForbidden());
        mvc.perform(get("/customers")).andExpect(status().isForbidden());
    }

    @Test
    void theAgentRoleExistsSoAnAdminCanAssignIt() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE role_name = 'ROLE_AGENT'", Long.class)).isEqualTo(1);
    }
}
