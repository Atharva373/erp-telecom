package com.atharva.erp_telecom.reconciliation;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice 6 from start to end, as a client sees it: only HTTP calls and real Kafka messages. A new customer in
 * Karnataka buys a new product, uses it, leaves, and gets one invoice; then the books are reconciled.
 */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureMockMvc
@DirtiesContext
@EmbeddedKafka(partitions = 1, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.partitions=1"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class CustomerToInvoiceIntegrationTest {

    private static final String TODAY = "2026-12-28";

    @TestConfiguration
    static class TwentyEighthOfDecember {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse(TODAY + "T12:00:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private ResultActions as(String role, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(user(role.toLowerCase()).roles(role)));
    }

    private ResultActions send(String role, String path, String body) throws Exception {
        return as(role, post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static int id(ResultActions answer, String field) throws Exception {
        return JsonPath.read(answer.andReturn().getResponse().getContentAsString(), field);
    }

    private void call(String eventId, int seconds, String at) throws Exception {
        send("ADMIN", "/dev/usage/events", """
                {"schemaVersion":1,"eventId":"%s","sourceSystem":"SW1","companyCode":"PHOTON_MH","subscriberId":"KA-1",
                 "usageType":"VOICE","quantity":"%d","unit":"SECONDS","occurredAt":"%s"}
                """.formatted(eventId, seconds, at)).andExpect(status().isAccepted());
    }

    private void awaitCharge(String eventId, double amount) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                as("ADMIN", get("/dev/usage/status").param("sourceSystem", "SW1").param("eventId", eventId))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("POSTED"))
                        .andExpect(jsonPath("$.amount").value(amount))
                        .andExpect(jsonPath("$.journal.balanced").value(true)));
    }

    @Test
    void fromANewCustomerToAReconciledInvoice() throws Exception {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));   // moves the id counters past the seed

        // The product and its price
        ResultActions product = send("ADMIN", "/products", """
                {"productCode": "VOICE_KA", "productName": "Voice Karnataka", "productCategory": "MOBILE",
                 "chargePlans": [{"planType": "POSTPAID", "billingCycle": "MONTHLY", "currency": "INR", "defaultPlan": true}]}
                """).andExpect(status().isCreated());
        int plan = id(product, "$.chargePlans[0].chargePlanId");
        send("ADMIN", "/dev/usage/prices", """
                {"chargePlanId": %d, "usageType": "VOICE", "ratePerUnit": 0.02, "effectiveFrom": "2026-12-01", "reason": "Launch"}
                """.formatted(plan)).andExpect(status().isOk());

        // The customer, with an own billing account in Karnataka that is billed up to the 28th
        int customer = id(send("AGENT", "/customers", """
                {"type": "INDIVIDUAL", "firstName": "Asha", "lastName": "Rao", "email": "asha@example.com", "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");
        int account = id(send("AGENT", "/customers/" + customer + "/billing-accounts", """
                {"companyCode": "PHOTON_MH", "currencyCode": "INR", "billCycleDay": 29, "paymentTermDays": 15, "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");

        // A call before there is a subscription is rejected and kept
        call("early", 300, TODAY + "T04:00:00Z");
        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForObject(
                "SELECT COUNT(*) FROM rejected_usage WHERE source_event_id = 'early'", Long.class) == 1);

        // Order and activation
        ResultActions order = send("AGENT", "/orders", """
                {"customerId": %d, "billingAccountId": %d, "lines": [{"productId": %d}]}
                """.formatted(customer, account, id(product, "$.productId"))).andExpect(status().isCreated());
        int orderId = id(order, "$.orderId");
        jdbc.update("UPDATE orders SET created_on = ?::timestamp WHERE order_id = ?", TODAY, orderId);   // the test clock's day
        int subscription = id(send("AGENT", "/orders/" + orderId + "/activate", """
                {"lines": [{"orderLineId": %d, "subscriberId": "KA-1", "phone": "919800000029"}]}
                """.formatted(id(order, "$.lines[0].orderLineId"))).andExpect(status().isOk()), "$[0].subscriptionId");

        // Now the rejected call can be charged
        send("ADMIN", "/dev/usage/rejected/replays", "{\"sourceSystem\":\"SW1\",\"eventId\":\"early\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.usageStatus").value("POSTED"));
        awaitCharge("early", 6.00);

        // The customer leaves. A call from before that arrives late and is still charged
        send("AGENT", "/subscriptions/" + subscription + "/terminate",
                "{\"endDate\": \"" + TODAY + "\", \"reason\": \"Moved away\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("TERMINATED"));
        call("late", 150, TODAY + "T05:00:00Z");
        awaitCharge("late", 3.00);

        // One invoice for both calls, with IGST because Karnataka is another state than the company's
        String run = as("ADMIN", post("/dev/billing/runs").param("runDate", TODAY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(1)).andExpect(jsonPath("$.failed").value(0))
                .andReturn().getResponse().getContentAsString();
        as("ADMIN", get("/dev/billing/invoices/" + JsonPath.read(run, "$.invoiceNumbers[0]"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.billingAccountId").value(account))
                .andExpect(jsonPath("$.status").value("POSTED"))
                .andExpect(jsonPath("$.subTotal").value(9.00))
                .andExpect(jsonPath("$.cgst").value(0.0)).andExpect(jsonPath("$.sgst").value(0.0))
                .andExpect(jsonPath("$.igst").value(1.62)).andExpect(jsonPath("$.totalAmount").value(10.62));

        as("ADMIN", post("/dev/reconciliation/runs").param("asOf", TODAY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BALANCED"))
                .andExpect(jsonPath("$.errorCount").value(0)).andExpect(jsonPath("$.warningCount").value(0));
    }
}
