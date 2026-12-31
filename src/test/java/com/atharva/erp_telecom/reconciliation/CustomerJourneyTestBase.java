package com.atharva.erp_telecom.reconciliation;

import com.jayway.jsonpath.JsonPath;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
 * For tests that follow one customer from start to end, as a client sees it: a customer in Karnataka who starts in the
 * middle of a bill cycle on a plan with a one-off and a monthly fee, and makes one call.
 */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureMockMvc
@Import(CustomerJourneyTestBase.MovingClock.class)    // a nested configuration is not inherited
@DirtiesContext
@EmbeddedKafka(partitions = 1, topics = {"usage.events.v1", "usage.events.v1.DLT"})
@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.partitions=1"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
abstract class CustomerJourneyTestBase {

    /** The time it is for the app. The test moves it forward. */
    static volatile Instant now = Instant.parse("2026-12-20T12:00:00Z");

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

    int account;
    int subscription;

    ResultActions as(String role, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.with(user(role.toLowerCase()).roles(role)));
    }

    ResultActions send(String role, String path, String body) throws Exception {
        return as(role, post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    static int id(ResultActions answer, String field) throws Exception {
        return JsonPath.read(answer.andReturn().getResponse().getContentAsString(), field);
    }

    /** Makes it this day, bills the cycle that ended the day before, and expects one invoice. */
    ResultActions billOn(String day, String cycleEnd) throws Exception {
        now = Instant.parse(day + "T05:00:00Z");
        String run = as("ADMIN", post("/dev/billing/runs").param("runDate", cycleEnd)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicesCreated").value(1)).andExpect(jsonPath("$.failed").value(0))
                .andReturn().getResponse().getContentAsString();
        return as("ADMIN", get("/dev/billing/invoices/" + JsonPath.read(run, "$.invoiceNumbers[0]")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("POSTED"));
    }

    void expectBalanced(String asOf) throws Exception {
        as("ADMIN", post("/dev/reconciliation/runs").param("asOf", asOf)).andExpect(status().isOk())
                .andExpect(jsonPath("$.errorCount").value(0)).andExpect(jsonPath("$.warningCount").value(0))
                .andExpect(jsonPath("$.status").value("BALANCED"));
    }

    /** Until 20 December 2026: in service from the 15th, bill day 5, call of 9.00. */
    void startCustomer() throws Exception {
        now = Instant.parse("2026-12-20T12:00:00Z");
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
        account = id(send("AGENT", "/customers/" + customer + "/billing-accounts", """
                {"companyCode": "PHOTON_MH", "currencyCode": "INR", "billCycleDay": 5, "paymentTermDays": 15, "stateCode": "29"}
                """).andExpect(status().isCreated()), "$.id");
        ResultActions order = send("AGENT", "/orders", """
                {"customerId": %d, "billingAccountId": %d, "lines": [{"productId": %d}]}
                """.formatted(customer, account, id(product, "$.productId"))).andExpect(status().isCreated());
        // created_on is written with the real clock; the test has days of its own.
        jdbc.update("UPDATE orders SET created_on = '2026-12-14' WHERE order_id = ?", id(order, "$.orderId"));
        subscription = id(send("AGENT", "/orders/" + id(order, "$.orderId") + "/activate", """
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
    }
}
