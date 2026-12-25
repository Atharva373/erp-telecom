package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.domain.event.UsageInvoiceAccountingEvent;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.accounting.service.AccountingService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Slice 7 step 2: where an invoice with fees lands in the ledger, on a database that was made before slice 7. */
@Testcontainers(disabledWithoutDocker = true)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "photon.usage.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
@Sql(scripts = "/usage-slice1-seed.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class InvoiceJournalIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @Autowired AccountingService accounting;
    @Autowired JdbcTemplate jdbc;

    @BeforeAll
    void upgradeADatabaseFromBeforeSlice7() throws Exception {
        jdbc.update("DELETE FROM posting_rule_lines WHERE amount_expression LIKE '%FEE%'");
        jdbc.update("UPDATE posting_rule_lines SET amount_expression = '#AMOUNT' WHERE amount_expression = '#USAGE_AMOUNT'");
        jdbc.update("DELETE FROM chart_of_accounts WHERE account_code IN ('4200', '4300')");
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
        String upgrade = Files.readString(Path.of("docs/demo/slice7-upgrade.sql"));
        jdbc.execute(upgrade);
        jdbc.execute(upgrade);   // a second time changes nothing
    }

    private List<String> journal(String invoice, String amount, String monthly, String oneOff, String igst) {
        JournalEntryEntity journal = accounting.process(UsageInvoiceAccountingEvent.builder()
                .sourceTransactionId("BILLRUN:" + invoice).companyCode("PHOTON_MH").currencyCode("INR")
                .financeProfileId("11").invoiceId(1L)
                .amount(new BigDecimal(amount)).monthlyFeeAmount(new BigDecimal(monthly)).oneOffFeeAmount(new BigDecimal(oneOff))
                .cgstAmount(BigDecimal.ZERO).sgstAmount(BigDecimal.ZERO).igstAmount(new BigDecimal(igst))
                .postingDate(LocalDateTime.parse("2026-12-31T23:59:59")).build()).journal();
        return jdbc.queryForList("SELECT account_code || ' ' || entry_type || ' ' || amount FROM journal_entry_lines "
                + "WHERE journal_entry_id = ? ORDER BY sort_order", String.class, journal.getId());
    }

    @Test
    void feesBecomeRevenueAndUsageLeavesUnbilled() {
        assertThat(journal("BOTH", "847.03", "338.03", "500.00", "152.47")).containsExactly("1100 DEBIT 999.50",
                "1150 CREDIT 9.00", "4200 CREDIT 338.03", "4300 CREDIT 500.00", "2230 CREDIT 152.47");
    }

    @Test
    void anInvoiceWithOnlyUsageIsPostedAsBefore() {
        assertThat(journal("USAGE", "12.50", "0", "0", "2.25"))
                .containsExactly("1100 DEBIT 14.75", "1150 CREDIT 12.50", "2230 CREDIT 2.25");
    }

    @Test
    void anInvoiceWithOnlyAFeeDoesNotTouchUnbilled() {
        assertThat(journal("FEE", "499.00", "499.00", "0", "89.82"))
                .containsExactly("1100 DEBIT 588.82", "4200 CREDIT 499.00", "2230 CREDIT 89.82");
    }
}
