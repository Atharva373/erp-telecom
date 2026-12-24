package com.atharva.erp_telecom.salesorder;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import com.atharva.erp_telecom.usage.UsageEvent;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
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
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 6 step 5: an order becomes subscriptions. Customer 1, billing account 11 and product 1 come from the seed. */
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
class ActivationIntegrationTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Kolkata"));

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SubscriptionService subscriptions;
    @Autowired MediationService mediation;

    @BeforeAll
    void upgradeADatabaseFromBeforeThisStep() throws Exception {
        jdbc.execute("ALTER TABLE orders DROP CONSTRAINT orders_status_check");
        jdbc.execute("ALTER TABLE orders ADD CONSTRAINT orders_status_check "
                + "CHECK (status IN ('CREATED', 'PENDING', 'PAID', 'CANCELLED', 'VOID'))");
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
    }

    /** Places an order with this many lines and returns its id. */
    private int order(int lines) throws Exception {
        String body = "{\"customerId\": 1, \"billingAccountId\": 11, \"lines\": ["
                + String.join(",", java.util.Collections.nCopies(lines, "{\"productId\": 1}")) + "]}";
        return JsonPath.read(mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.orderId");
    }

    private List<Long> linesOf(int order) {
        return jdbc.queryForList("SELECT order_item_id FROM order_items WHERE order_id = ? ORDER BY order_item_id", Long.class, order);
    }

    private static String line(long orderLine, String subscriberId, String more) {
        return "{\"orderLineId\": " + orderLine + ", \"subscriberId\": \"" + subscriberId + "\"" + more + "}";
    }

    private ResultActions activate(int order, String... lines) throws Exception {
        return mvc.perform(post("/orders/" + order + "/activate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\": [" + String.join(",", lines) + "]}"));
    }

    private void refused(ResultActions call, String message) throws Exception {
        call.andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(startsWith(message)));
    }

    private String statusOf(int order) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE order_id = ?", String.class, order);
    }

    private long subscriptionsOf(int order) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM contracts c JOIN order_items i ON i.order_item_id = c.order_item_id "
                + "WHERE i.order_id = ?", Long.class, order);
    }

    private static UsageEvent call(String eventId, String subscriberId) {
        return new UsageEvent(1, eventId, "TEST", "PHOTON_MH", subscriberId, UsageType.VOICE, new BigDecimal("60"),
                UsageUnit.SECONDS, Instant.now());
    }

    @Test
    void everyLineBecomesASubscriptionThatUsageCanBeChargedTo() throws Exception {
        int order = order(2);
        List<Long> lines = linesOf(order);
        assertThatThrownBy(() -> mediation.mediateAndRate(call("early", "A-1"))).isInstanceOf(InvalidUsageEventException.class);

        activate(order, line(lines.get(1), "A-2", ""), line(lines.get(0), "A-1", ", \"phone\": \"919800000011\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].subscriberId").value("A-1"))
                .andExpect(jsonPath("$[0].subscriptionNumber").value(startsWith("CON-0")))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].phone").value("919800000011"))
                .andExpect(jsonPath("$[0].customerId").value(1))
                .andExpect(jsonPath("$[0].billingAccountId").value(11))
                .andExpect(jsonPath("$[0].chargePlanId").value(1))
                .andExpect(jsonPath("$[0].startDate").value(TODAY.toString()))
                .andExpect(jsonPath("$[1].orderLineId").value(lines.get(1)));
        assertThat(statusOf(order)).isEqualTo("ACTIVATED");

        MediatedUsageEntity charge = mediation.mediateAndRate(call("early", "A-1"));   // the same event, now accepted
        assertThat(charge.getFinanceProfileId()).isEqualTo(11);
        assertThat(charge.getAmount()).isEqualByComparingTo("6.00");
        mvc.perform(post("/orders/" + order + "/cancel")).andExpect(status().isConflict());
    }

    @Test
    void activatingTwiceReturnsTheSameSubscriptions() throws Exception {
        int order = order(1);
        String line = line(linesOf(order).get(0), "B-1", "");
        String first = activate(order, line).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = activate(order, line).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(second).isEqualTo(first);
        assertThat(subscriptionsOf(order)).isEqualTo(1);
    }

    @Test
    void theRequestMustMatchTheOrder() throws Exception {
        int order = order(2);
        List<Long> lines = linesOf(order);
        String one = line(lines.get(0), "C-1", "");
        refused(activate(order, one), "The request must have every line of order");
        refused(activate(order, one, line(999999, "C-2", "")), "The request must have every line of order");
        refused(activate(order, one, line(lines.get(0), "C-2", "")), "Order line " + lines.get(0) + " is in the request twice");
        refused(activate(order, one, line(lines.get(1), "C-1", "")), "Subscriber id C-1 is in the request twice");
        activate(order, one, line(lines.get(1), "C 2", "")).andExpect(status().isBadRequest());
        activate(999999, one).andExpect(status().isNotFound());
        assertThat(statusOf(order)).isEqualTo("CREATED");
        assertThat(subscriptionsOf(order)).isZero();
    }

    @Test
    void aSubscriberIdIsNeverUsedAgainAndTheOrderStaysAsItWas() throws Exception {
        int first = order(1);
        activate(first, line(linesOf(first).get(0), "D-1", "")).andExpect(status().isOk());
        jdbc.update("UPDATE contracts SET contract_status = 'TERMINATED', contract_end_date = contract_start_date WHERE subscriber_id = 'D-1'");
        int second = order(2);
        List<Long> lines = linesOf(second);
        activate(second, line(lines.get(0), "D-2", ""), line(lines.get(1), "D-1", "")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Subscriber ids already used, also if that subscription has ended: [D-1]"));
        assertThat(subscriptionsOf(second)).isZero();
        assertThat(statusOf(second)).isEqualTo("CREATED");
    }

    @Test
    void theStartDateIsFromTheOrderDateToToday() throws Exception {
        int order = order(1);
        long line = linesOf(order).get(0);
        jdbc.update("UPDATE orders SET created_on = created_on - INTERVAL '3 days' WHERE order_id = ?", order);
        LocalDate orderDate = jdbc.queryForObject("SELECT created_on::date FROM orders WHERE order_id = ?", LocalDate.class, order);
        refused(activate(order, line(line, "E-1", ", \"startDate\": \"" + TODAY.plusDays(1) + "\"")), "startDate");
        refused(activate(order, line(line, "E-1", ", \"startDate\": \"" + orderDate.minusDays(1) + "\"")), "startDate");
        activate(order, line(line, "E-1", ", \"startDate\": \"" + orderDate + "\"")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].startDate").value(orderDate.toString()));
    }

    @Test
    void aCancelledOrderCannotBeActivated() throws Exception {
        int order = order(1);
        mvc.perform(post("/orders/" + order + "/cancel")).andExpect(status().isOk());
        activate(order, line(linesOf(order).get(0), "F-1", "")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("is CANCELLED")));
    }

    @Test
    void twoActivationsAtTheSameTimeMakeOneSetOfSubscriptions() throws Exception {
        for (int round = 0; round < 5; round++) {
            int order = order(2);
            List<Long> lines = linesOf(order);
            ActivationRequest request = request(lines.get(0), "G-" + round + "-1", lines.get(1), "G-" + round + "-2");
            List<Object> results = together(
                    () -> subscriptions.activate((long) order, request, "one").stream().map(Contract::getContractId).toList(),
                    () -> subscriptions.activate((long) order, request, "two").stream().map(Contract::getContractId).toList());
            assertThat(results.get(0)).isEqualTo(results.get(1));
            assertThat(subscriptionsOf(order)).isEqualTo(2);
        }
    }

    @Test
    void twoOrdersCannotTakeTheSameSubscriberId() throws Exception {
        for (int round = 0; round < 5; round++) {
            int a = order(2);
            int b = order(2);
            String shared = "H-" + round;
            ActivationRequest forA = request(linesOf(a).get(0), shared + "-a", linesOf(a).get(1), shared);
            ActivationRequest forB = request(linesOf(b).get(0), shared + "-b", linesOf(b).get(1), shared);
            List<Object> results = together(() -> subscriptions.activate((long) a, forA, "one"),
                    () -> subscriptions.activate((long) b, forB, "two"));
            assertThat(results).filteredOn(ConflictException.class::isInstance).hasSize(1);
            boolean aLost = results.get(0) instanceof ConflictException;
            assertThat(statusOf(aLost ? a : b)).isEqualTo("CREATED");
            assertThat(subscriptionsOf(aLost ? a : b)).isZero();   // not even the line with a free id
            assertThat(subscriptionsOf(aLost ? b : a)).isEqualTo(2);
        }
    }

    private static ActivationRequest request(long line1, String subscriber1, long line2, String subscriber2) {
        return new ActivationRequest(List.of(new ActivationRequest.Line(line1, subscriber1, null, null),
                new ActivationRequest.Line(line2, subscriber2, null, null)));
    }

    /** Runs both at once. A result is the return value or the exception. */
    private static List<Object> together(Callable<Object> first, Callable<Object> second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Object>> futures = List.of(first, second).stream().map(task -> pool.submit(() -> {
                start.await();
                try {
                    return task.call();
                } catch (RuntimeException e) {
                    return (Object) e;
                }
            })).toList();
            return List.of(futures.get(0).get(), futures.get(1).get());
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void subscriptionsAreFoundByCustomerAccountAndSubscriberId() throws Exception {
        int order = order(1);
        int id = JsonPath.read(activate(order, line(linesOf(order).get(0), "J-1", "")).andReturn().getResponse()
                .getContentAsString(), "$[0].subscriptionId");
        mvc.perform(get("/subscriptions").param("subscriberId", "J-1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.subscriptions[0].subscriptionId").value(id));
        mvc.perform(get("/subscriptions").param("customerId", "1").param("billingAccountId", "11").param("size", "1"))
                .andExpect(jsonPath("$.subscriptions.length()").value(1));
        mvc.perform(get("/subscriptions").param("customerId", "999999")).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/subscriptions").param("size", "100")).andExpect(jsonPath("$.subscriptions[?(@.subscriberId == 'SUB-1001')]").exists());
        mvc.perform(get("/subscriptions/" + id)).andExpect(status().isOk()).andExpect(jsonPath("$.subscriberId").value("J-1"));
        mvc.perform(get("/subscriptions/999999")).andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "USER")
    void aPlainUserHasNoAccess() throws Exception {
        activate(1, line(1, "K-1", "")).andExpect(status().isForbidden());
        mvc.perform(get("/subscriptions")).andExpect(status().isForbidden());
    }
}
