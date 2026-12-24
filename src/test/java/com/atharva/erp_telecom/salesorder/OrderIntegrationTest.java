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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice 6 step 4: orders over HTTP. From the seed: customer 1 with billing account 11, product 1 with plan 1, and
 * order 1, which is PAID and has a subscription.
 */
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
@WithMockUser(username = "agent-1", roles = "AGENT")
class OrderIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private long fibre;
    private long basicPlan;
    private long fastPlan;

    @BeforeAll
    void addProductsAndAccounts() throws Exception {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
        fibre = product("FIBRE", true);
        basicPlan = plan(fibre, "POSTPAID", "INR", true, "499", "1000");
        fastPlan = plan(fibre, "POSTPAID", "INR", false, "999", null);
    }

    private long product(String code, boolean active) {
        return jdbc.queryForObject("INSERT INTO product (product_code, product_name, product_category, active, bundle, "
                + "created_on, updated_on) VALUES (?, ?, 'INTERNET', ?, false, NOW(), NOW()) RETURNING product_id",
                Long.class, code, code, active);
    }

    private long plan(long product, String type, String currency, boolean isDefault, String recurring, String oneOff) {
        return jdbc.queryForObject("INSERT INTO charge_plan (product_id, plan_type, is_default, billing_cycle, currency, "
                + "recurring_charge, one_off_charge, created_on, updated_on) VALUES (?, ?, ?, 'MONTHLY', ?, ?::numeric, "
                + "?::numeric, NOW(), NOW()) RETURNING charge_plan_id",
                Long.class, product, type, isDefault, currency, recurring, oneOff);
    }

    private static String line(long product, Long plan) {
        return "{\"productId\": " + product + (plan == null ? "" : ", \"chargePlanId\": " + plan) + "}";
    }

    private static String order(long customer, long account, String... lines) {
        return "{\"customerId\": " + customer + ", \"billingAccountId\": " + account + ", \"lines\": ["
                + String.join(",", lines) + "]}";
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int created(String body) throws Exception {
        return JsonPath.read(create(body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.orderId");
    }

    private void refused(String body, String message) throws Exception {
        create(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(startsWith(message)));
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
    }

    @Test
    void anOrderKeepsTheChosenPlansAndMakesNoInvoice() throws Exception {
        long invoices = count("invoice");
        long contracts = count("contracts");
        int id = created(order(1, 11, line(fibre, null), line(fibre, fastPlan), line(fibre, fastPlan)));
        mvc.perform(get("/orders/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNumber").value(startsWith("ORD-0")))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.billingAccountId").value(11))
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[0].chargePlan.chargePlanId").value(basicPlan))
                .andExpect(jsonPath("$.lines[0].price").value(1499.0))
                .andExpect(jsonPath("$.lines[1].chargePlan.chargePlanId").value(fastPlan))
                .andExpect(jsonPath("$.lines[1].price").value(999.0))
                .andExpect(jsonPath("$.totalAmount").value(3497.0))
                .andExpect(jsonPath("$.createdBy").value("agent-1"));
        assertThat(count("invoice")).isEqualTo(invoices);
        assertThat(count("contracts")).isEqualTo(contracts);
    }

    @Test
    void twoOrdersInTheSameSecondGetDifferentNumbers() throws Exception {
        int first = created(order(1, 11, line(1, null)));
        int second = created(order(1, 11, line(1, null)));
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT order_number) FROM orders WHERE order_id IN (?, ?)",
                Long.class, first, second)).isEqualTo(2);
    }

    @Test
    void theBillingAccountMustBelongToTheCustomerAndBeActive() throws Exception {
        long other = jdbc.queryForObject("INSERT INTO business_entity (business_entity_id, entity_type, first_name, last_name, "
                + "created_on, modified_on) VALUES (9001, 'INDIVIDUAL', 'Other', 'Person', NOW(), NOW()) RETURNING business_entity_id", Long.class);
        jdbc.update("INSERT INTO finance_profile (finance_profile_id, business_entity_id, profile_type, profile_code, control_account_id, "
                + "currency_code, active, created_on, modified_on) VALUES (9001, 1, 'AP', 'T-AP', 1, 'INR', true, NOW(), NOW()), "
                + "(9002, 1, 'AR', 'T-CLOSED', 1, 'INR', false, NOW(), NOW())");
        refused(order(other, 11, line(1, null)), "Customer 9001 has no billing account 11");
        refused(order(1, 999999, line(1, null)), "Customer 1 has no billing account 999999");
        refused(order(1, 9001, line(1, null)), "Customer 1 has no billing account 9001");
        refused(order(1, 9002, line(1, null)), "Billing account 9002 is not active");
    }

    @Test
    void everyLineMustBeSellable() throws Exception {
        long retired = product("RETIRED", false);
        plan(retired, "POSTPAID", "INR", true, "1", null);
        long prepaid = product("PREPAID", true);
        plan(prepaid, "PREPAID", "INR", true, "1", null);
        long dollars = product("DOLLARS", true);
        plan(dollars, "POSTPAID", "USD", true, "1", null);
        long orders = count("orders");
        String good = line(fibre, null);
        refused(order(1, 11, good, line(999999, null)), "Product 999999 does not exist");
        refused(order(1, 11, good, line(retired, null)), "Product " + retired + " does not exist or is not sold");
        refused(order(1, 11, good, line(1, fastPlan)), "Product POSTPAID_499 has no plan " + fastPlan);
        refused(order(1, 11, good, line(prepaid, null)), "PREPAID plans are not supported yet");
        refused(order(1, 11, good, line(dollars, null)), "Plan ");
        create(order(1, 11)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.lines").exists());
        create(order(1, 11, "{}")).andExpect(status().isBadRequest());
        assertThat(count("orders")).isEqualTo(orders);
    }

    @Test
    void onlyANewOrderCanBeCancelled() throws Exception {
        int id = created(order(1, 11, line(1, null)));
        mvc.perform(post("/orders/" + id + "/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(post("/orders/" + id + "/cancel")).andExpect(status().isOk());   // twice is safe
        mvc.perform(post("/orders/1/cancel")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Order ORD-1 is PAID, and only a CREATED order can be cancelled"));
        mvc.perform(post("/orders/999999/cancel")).andExpect(status().isNotFound());
        mvc.perform(delete("/orders/" + id)).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void ordersAreListedPerCustomerNewestFirst() throws Exception {
        int id = created(order(1, 11, line(1, null)));
        mvc.perform(get("/orders").param("customerId", "1").param("size", "1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.orders.length()").value(1))
                .andExpect(jsonPath("$.orders[0].orderId").value(id));
        mvc.perform(get("/orders").param("customerId", "999999")).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/orders").param("size", "101")).andExpect(status().isBadRequest());
        // An order from before slice 6 has no billing account and no plan, and can still be read.
        mvc.perform(get("/orders/1")).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].chargePlan").isEmpty());
        mvc.perform(get("/orders/999999")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "USER")
    void aPlainUserNoLongerSeesOrders() throws Exception {
        mvc.perform(get("/orders")).andExpect(status().isForbidden());
        mvc.perform(get("/orders/1")).andExpect(status().isForbidden());
        create(order(1, 11, line(1, null))).andExpect(status().isForbidden());
    }
}
