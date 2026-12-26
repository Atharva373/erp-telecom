package com.atharva.erp_telecom.reconciliation;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** For reports that need more than billing makes: journals of any account on any day. Today is 20 February 2027. */
@Import(ReportTestBase.TwentiethOfFebruary.class)
abstract class ReportTestBase extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    /** Writes a journal straight into the tables. */
    void book(String day, String debitAccount, String creditAccount, String amount) {
        Long journal = jdbc.queryForObject("""
                INSERT INTO journal_entries (event_type, company_code, posting_rule_id, ledger, total_debit, total_credit, posting_date,
                                             currency_code, balanced, posted, reversed, created_on)
                VALUES ('PERIOD_ACCRUAL_POSTED', 'PHOTON_MH', 1, 'PRIMARY', ?, ?, ?::timestamp, 'INR', true, true, false, NOW())
                RETURNING id""", Long.class, new BigDecimal(amount), new BigDecimal(amount), day + " 10:00:00");
        for (String[] line : new String[][]{{debitAccount, "DEBIT"}, {creditAccount, "CREDIT"}}) {
            jdbc.update("""
                    INSERT INTO journal_entry_lines (journal_entry_id, account_code, account_name, account_category, entry_type, amount, created_on)
                    SELECT ?, account_code, account_name, category, ?, ?, NOW() FROM chart_of_accounts WHERE account_code = ?""",
                    journal, line[1], new BigDecimal(amount), line[0]);
        }
    }
}
