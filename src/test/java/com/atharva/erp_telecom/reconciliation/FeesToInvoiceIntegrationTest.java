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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Slice 7 from start to end, as a client sees it: a customer in Karnataka starts in the middle of a bill cycle on a
 * plan with a one-off and a monthly fee, gets three invoices, and leaves in the middle of the last cycle.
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
class FeesToInvoiceIntegrationTest {

    /** The time it is for the app. The test moves it forward. */
    private static volatile Instant now = Instant.parse("2026-12-20T12:00:00Z");

    @TestConfiguration
    static class MovingClock {
        @Bean
        @Primary
        Clock testClock() {
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneId.of("Asia/Kolkata");
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return Clock.fixed(now, zone);
                }

                @Override
                public Instant instant() {
                    return now;
                }
            };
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

    /** Makes it this day, bills the cycle that ended the day before, and expects one invoice. */
    private ResultActions billOn(String day, String cycleEnd) throws Exception {
        now = Instant.parse(day + "T05:00:00Z");
        String run = as("ADMIN", post("/dev/billing/runs").param("runDate", cycleEnd)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(1)).andExpect(jsonPath("$.failed").value(0))
                .andReturn().getResponse().getContentAsString();
        return as("ADMIN", get("/dev/billing/invoices/" + JsonPath.read(run, "$.invoiceNumbers[0]")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
    }

    private ResultActions terminate(int subscription, String endDate) throws Exception {
        return send("AGENT", "/subscriptions/" + subscription + "/terminate",
                "{\"endDate\": \"" + endDate + "\", \"reason\": \"Moved away\"}");
    }

    private void expectBalanced(String asOf) throws Exception {
        as("ADMIN", post("/dev/reconciliation/runs").param("asOf", asOf)).andExpect(status().isOk())
                .andExpect(jsonPath("$.errorCount").value(0)).andExpect(jsonPath("$.warningCount").value(0))
                .andExpect(jsonPath("$.status").value("BALANCED"));
    }

    @Test
    void aSubscriptionWithFeesFromTheFirstInvoiceToTheLast() throws Exception {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));   // moves the id counters past the seed
        jdbc.update("""
                INSERT INTO posting_periods (company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                VALUES (1, 2027, 1, 'OPEN', '2027-01-01 00:00:00', '2027-01-31 23:59:59', NOW()),
                       (1, 2027, 2, 'OPEN', '2027-02-01 00:00:00', '2027-02-28 23:59:59', NOW()),
                       (1, 2027, 3, 'OPEN', '2027-03-01 00:00:00', '2027-03-31 23:59:59', NOW())""");

        ResultActions product = send("ADMIN", "/products", """
                {"productCode": "MOBILE_499", "productName": "Mobile 499", "productCategory": "MOBILE",
                 "chargePlans": [{"planType": "POSTPAID", "billingCycle": "MONTHLY", "currency": "INR", "defaultPlan": true,
                                  "recurringCharge": 499.00, "oneOffCharge": 500.00}]}
                """).andExpect(status().isCreated());
        send("ADMIN", "/dev/usage/prices", """
                {"chargePlanId": %d, "usageType": "VOICE", "ratePerUnit": 0.02, "effectiveFrom": "2026-12-01", "reason": "Launch"}
                """.formatted(id(product, "$.chargePlans[0].chargePlanId"))).andExpect(status().isOk());
        int customer = id(send("AGENT", "/customers", """
                {"type": "INDIVIDUAL", "firstName": "Asha", "lastName": "Rao", "email": "asha@example.com", "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");
        int account = id(send("AGENT", "/customers/" + customer + "/billing-accounts", """
                {"companyCode": "PHOTON_MH", "currencyCode": "INR", "billCycleDay": 5, "paymentTermDays": 15, "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");
        ResultActions order = send("AGENT", "/orders", """
                {"customerId": %d, "billingAccountId": %d, "lines": [{"productId": %d}]}
                """.formatted(customer, account, id(product, "$.productId"))).andExpect(status().isCreated());
        // created_on is written with the real clock; the test has days of its own.
        jdbc.update("UPDATE orders SET created_on = '2026-12-14' WHERE order_id = ?", id(order, "$.orderId"));
        int subscription = id(send("AGENT", "/orders/" + id(order, "$.orderId") + "/activate", """
                {"lines": [{"orderLineId": %d, "subscriberId": "KA-499", "startDate": "2026-12-15"}]}
                """.formatted(id(order, "$.lines[0].orderLineId"))).andExpect(status().isOk()), "$[0].subscriptionId");
        jdbc.update("UPDATE contracts SET created_on = '2026-12-20' WHERE contract_id = ?", subscription);

        send("ADMIN", "/dev/usage/events", """
                {"schemaVersion":1,"eventId":"call","sourceSystem":"SW1","companyCode":"PHOTON_MH","subscriberId":"KA-499",
                 "usageType":"VOICE","quantity":"450","unit":"SECONDS","occurredAt":"2026-12-20T04:00:00Z"}
                """).andExpect(status().isAccepted());
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                as("ADMIN", get("/dev/usage/status").param("sourceSystem", "SW1").param("eventId", "call"))
                        .andExpect(jsonPath("$.status").value("POSTED")).andExpect(jsonPath("$.amount").value(9.0)));

        // First invoice: the one-off fee, 21 of 31 days, and the call
        billOn("2027-01-05", "2027-01-04")
                .andExpect(jsonPath("$.billingAccountId").value(account))
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[0].feeType").value("ONE_OFF"))
                .andExpect(jsonPath("$.lines[0].amount").value(500.0))
                .andExpect(jsonPath("$.lines[1].feeType").value("MONTHLY"))
                .andExpect(jsonPath("$.lines[1].firstDay").value("2026-12-15"))
                .andExpect(jsonPath("$.lines[1].lastDay").value("2027-01-04"))
                .andExpect(jsonPath("$.lines[1].amount").value(338.03))
                .andExpect(jsonPath("$.lines[2].usageType").value("VOICE"))
                .andExpect(jsonPath("$.subTotal").value(847.03)).andExpect(jsonPath("$.igst").value(152.47))
                .andExpect(jsonPath("$.totalAmount").value(999.5));
        expectBalanced("2027-01-06");

        // Second invoice: a whole month without any usage
        billOn("2027-02-05", "2027-02-04")
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andExpect(jsonPath("$.subTotal").value(499.0)).andExpect(jsonPath("$.totalAmount").value(588.82));

        // The customer leaves, but not before the last day that is already invoiced
        now = Instant.parse("2027-02-14T05:00:00Z");
        terminate(subscription, "2027-02-03").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("already invoiced up to 2027-02-04")));
        terminate(subscription, "2027-02-14").andExpect(status().isOk());

        // Last invoice: 10 of the 28 days from 5 February to 4 March
        billOn("2027-03-05", "2027-03-04")
                .andExpect(jsonPath("$.lines.length()").value(1))
                .andExpect(jsonPath("$.lines[0].lastDay").value("2027-02-14"))
                .andExpect(jsonPath("$.subTotal").value(178.21));
        expectBalanced("2027-03-06");
    }
}
