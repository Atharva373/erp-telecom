package com.atharva.erp_telecom.demo;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** The company, its accounts, posting rules, tax and the posting periods around today. */
@Component
@Profile("demo")
@RequiredArgsConstructor
class DemoBase {

    static final String COMPANY = "PHOTON_MH";

    private static final int MONTHS_BACK = 3;
    private static final int MONTHS_AHEAD = 12;

    private final JdbcTemplate jdbc;
    private final Clock ledgerClock;

    @Transactional
    public void create() {
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("demo/base.sql"));
            return null;
        });
        LocalDate thisMonth = LocalDate.now(ledgerClock).withDayOfMonth(1);
        for (int i = -MONTHS_BACK; i <= MONTHS_AHEAD; i++) {
            LocalDate month = thisMonth.plusMonths(i);
            LocalDateTime start = month.atStartOfDay();
            jdbc.update("""
                    INSERT INTO posting_periods (company_id, fiscal_year, posting_period, status, period_start, period_end, created_on)
                    SELECT company_id, ?, ?, 'OPEN', ?, ?, NOW() FROM companies WHERE company_code = ?""",
                    month.getYear(), month.getMonthValue(), start, start.plusMonths(1).minusSeconds(1), COMPANY);
        }
    }
}
