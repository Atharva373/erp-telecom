package com.atharva.erp_telecom.salesorder;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationService;
import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.salesorder.dto.TerminationRequest;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 6 step 6: a subscription ends, and its usage from before the end can still be charged and corrected. */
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
class TerminationIntegrationTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final LocalDate TODAY = LocalDate.now(INDIA);
    private static final LocalDate YESTERDAY = TODAY.minusDays(1);

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired SubscriptionService subscriptions;
    @Autowired MediationService mediation;
    @Autowired PlatformTransactionManager transactions;

    @BeforeAll
    void upgradeTheSeededDatabase() throws Exception {
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
    }

    /** An active subscription that started three days ago. */
    private long subscription(String subscriberId) throws Exception {
        int order = JsonPath.read(mvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 1, \"billingAccountId\": 11, \"lines\": [{\"productId\": 1}]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.orderId");
        long line = jdbc.queryForObject("SELECT order_item_id FROM order_items WHERE order_id = ?", Long.class, order);
        jdbc.update("UPDATE orders SET created_on = created_on - INTERVAL '4 days' WHERE order_id = ?", order);
        return subscriptions.activate((long) order, new ActivationRequest(List.of(
                new ActivationRequest.Line(line, subscriberId, null, TODAY.minusDays(3)))), "test").get(0).getContractId();
    }

    private ResultActions terminate(long id, LocalDate end) throws Exception {
        return mvc.perform(post("/subscriptions/" + id + "/terminate").contentType(MediaType.APPLICATION_JSON)
                .content("{\"endDate\": \"" + end + "\", \"reason\": \"Moved away\"}"));
    }

    private static UsageEvent call(String eventId, String subscriberId, Instant at) {
        return new UsageEvent(1, eventId, "TEST", "PHOTON_MH", subscriberId, UsageType.VOICE, new BigDecimal("60"),
                UsageUnit.SECONDS, at);
    }

    private static Instant firstMomentOf(LocalDate day) {
        return day.atStartOfDay(INDIA).toInstant();
    }

    @Test
    void lateUsageFromBeforeTheEndIsStillCharged() throws Exception {
        terminate(subscription("L-1"), YESTERDAY).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TERMINATED"))
                .andExpect(jsonPath("$.endDate").value(YESTERDAY.toString()))
                .andExpect(jsonPath("$.endReason").value("Moved away"));

        Instant lastSecond = firstMomentOf(TODAY).minusSeconds(1);
        assertThat(mediation.mediateAndRate(call("L-1-last", "L-1", lastSecond)).getAmount()).isEqualByComparingTo("6.00");
        assertThatThrownBy(() -> mediation.mediateAndRate(call("L-1-after", "L-1", firstMomentOf(TODAY))))
                .isInstanceOf(InvalidUsageEventException.class).hasMessageContaining("on " + TODAY);
        assertThatThrownBy(() -> mediation.mediateAndRate(call("L-1-before", "L-1", firstMomentOf(TODAY.minusDays(3)).minusSeconds(1))))
                .isInstanceOf(InvalidUsageEventException.class);
    }

    @Test
    void aChargeFromBeforeTheEndCanStillBeCorrected() throws Exception {
        long id = subscription("M-1");
        Instant at = firstMomentOf(YESTERDAY).plusSeconds(3600);
        MediatedUsageEntity charge = mediation.mediateAndRate(call("M-1-call", "M-1", at));
        terminate(id, YESTERDAY).andExpect(status().isOk());

        MediatedUsageEntity next = mediation.saveNextVersion(charge, new UsageEvent(1, "M-1-call", "TEST", "PHOTON_MH", "M-1",
                UsageType.VOICE, new BigDecimal("30"), UsageUnit.SECONDS, at));
        assertThat(next.getVersion()).isEqualTo(2);
        assertThat(next.getAmount()).isEqualByComparingTo("3.00");
    }

    @Test
    void usageAfterTheEndThatIsAlreadyChargedStopsTheTermination() throws Exception {
        long id = subscription("N-1");
        MediatedUsageEntity charge = mediation.mediateAndRate(call("N-1-call", "N-1", firstMomentOf(TODAY)));
        terminate(id, YESTERDAY).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(startsWith("1 usage records after " + YESTERDAY + " are already charged")));
        assertThat(subscriptions.get(id).getContractStatus().name()).isEqualTo("ACTIVE");

        jdbc.update("UPDATE mediated_usage SET status = 'REVERSED' WHERE id = ?", charge.getId());   // cancelled
        terminate(id, YESTERDAY).andExpect(status().isOk());
    }

    @Test
    void theEndDateIsFromTheStartDateToToday() throws Exception {
        long id = subscription("O-1");
        for (LocalDate wrong : List.of(TODAY.minusDays(4), TODAY.plusDays(1))) {
            terminate(id, wrong).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value(startsWith("endDate " + wrong)));
        }
        mvc.perform(post("/subscriptions/" + id + "/terminate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.endDate").exists()).andExpect(jsonPath("$.fieldErrors.reason").exists());
        terminate(id, TODAY.minusDays(3)).andExpect(status().isOk());
        terminate(id, TODAY.minusDays(3)).andExpect(status().isOk());      // the same again changes nothing
        terminate(id, TODAY).andExpect(status().isConflict());             // another end date is a different request
        terminate(999999, TODAY).andExpect(status().isNotFound());
    }

    @Test
    void terminationWaitsForUsageThatIsBeingCharged() throws Exception {
        long id = subscription("P-1");
        Object result = whileOpen(() -> mediation.mediateAndRate(call("P-1-call", "P-1", firstMomentOf(TODAY))),
                () -> subscriptions.terminate(id, new TerminationRequest(YESTERDAY, "race"), "test"));
        assertThat(result).isInstanceOf(ConflictException.class);
    }

    @Test
    void usageWaitsForATerminationAndIsThenRefused() throws Exception {
        long id = subscription("Q-1");
        Object result = whileOpen(() -> subscriptions.terminate(id, new TerminationRequest(YESTERDAY, "race"), "test"),
                () -> mediation.mediateAndRate(call("Q-1-call", "Q-1", firstMomentOf(TODAY))));
        assertThat(result).isInstanceOf(InvalidUsageEventException.class);
    }

    /** Runs the first in a transaction that stays open until the second is seen waiting for it. Returns what the second gave. */
    private Object whileOpen(Runnable first, Callable<Object> second) throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Object> waiting = new TransactionTemplate(transactions).execute(tx -> {
                first.run();
                Future<Object> started = pool.submit(() -> {
                    try {
                        return second.call();
                    } catch (RuntimeException e) {
                        return e;
                    }
                });
                org.awaitility.Awaitility.await().until(() -> started.isDone() || jdbc.queryForObject(
                        "SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'", Long.class) > 0);
                assertThat(started.isDone()).as("the second must wait").isFalse();
                return started;
            });
            return waiting.get();
        } finally {
            pool.shutdown();
        }
    }

    @Test
    @WithMockUser(roles = "USER")
    void aPlainUserCannotTerminate() throws Exception {
        terminate(1, TODAY).andExpect(status().isForbidden());
    }
}
