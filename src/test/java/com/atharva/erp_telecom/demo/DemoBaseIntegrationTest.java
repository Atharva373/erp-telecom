package com.atharva.erp_telecom.demo;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The company and the users of the demo, and that a second start changes nothing. */
class DemoBaseIntegrationTest extends DemoIntegrationTestBase {

    @Test
    void thereIsACompanyWithRulesAndOpenPeriodsAroundToday() {
        assertThat(count("posting_rules")).isEqualTo(6);
        // 20 lines: every rule found its accounts.
        assertThat(count("posting_rule_lines")).isEqualTo(20);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        for (int back = 0; back <= 3; back++) {
            assertThat(jdbc.queryForObject("SELECT status FROM posting_periods WHERE ? BETWEEN period_start AND period_end",
                    String.class, today.withDayOfMonth(1).minusMonths(back).atStartOfDay())).isEqualTo("OPEN");
        }
    }

    @Test
    void everyDemoUserHasExactlyItsRole() throws Exception {
        assertThat(jdbc.queryForList("""
                SELECT u.user_name || ' ' || string_agg(r.role_name, ',') FROM users u
                JOIN users_roles_join j ON j.user_id = u.user_id JOIN roles r ON r.role_id = j.role_id
                GROUP BY u.user_name ORDER BY 1""", String.class))
                .containsExactly("admin ROLE_ADMIN", "agent ROLE_AGENT", "auditor ROLE_AUDITOR", "finance ROLE_FINANCE");
        String report = "/reports/trial-balance?companyCode=PHOTON_MH&asOf=" + LocalDate.now(ZoneId.of("Asia/Kolkata"));
        mvc.perform(get(report).header(HttpHeaders.AUTHORIZATION, bearer("auditor"))).andExpect(status().isOk());
        mvc.perform(get(report).header(HttpHeaders.AUTHORIZATION, bearer("agent"))).andExpect(status().isForbidden());
        mvc.perform(post("/dev/billing/runs").param("runDate", "2026-01-01")
                .header(HttpHeaders.AUTHORIZATION, bearer("auditor"))).andExpect(status().isForbidden());
    }

    @Test
    void aSecondStartLeavesTheDataAlone() {
        long users = count("users"), periods = count("posting_periods"), customers = count("business_entity");
        demo.run(arguments);
        assertThat(count("users")).isEqualTo(users);
        assertThat(count("posting_periods")).isEqualTo(periods);
        assertThat(count("business_entity")).isEqualTo(customers);
    }

    @Test
    void aStartThatWasInterruptedIsReported() {
        jdbc.update("UPDATE users SET user_name = 'admin-hidden' WHERE user_name = 'admin'");
        try {
            assertThatThrownBy(() -> demo.run(arguments)).hasMessageContaining("down -v");
        } finally {
            jdbc.update("UPDATE users SET user_name = 'admin' WHERE user_name = 'admin-hidden'");
        }
    }
}
