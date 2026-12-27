package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.accounting.domain.event.EarnedFeesAccountingEvent;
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
        jdbc.update("DELETE FROM posting_rule_lines WHERE posting_rule_id IN (5, 6)");
        jdbc.update("DELETE FROM posting_rules WHERE event_type IN ('REVENUE_RECOGNIZED_SUBSCRIPTION', 'REVENUE_REVERSAL')");
        jdbc.update("DELETE FROM chart_of_accounts WHERE account_code IN ('4200', '4300')");
        jdbc.execute(Files.readString(Path.of("docs/demo/slice6-upgrade.sql")));
        String upgrade = Files.readString(Path.of("docs/demo/slice7-upgrade.sql"));
        jdbc.execute(upgrade);
        jdbc.execute(upgrade);   // a second time changes nothing
        String slice10 = Files.readString(Path.of("docs/demo/slice10-upgrade.sql"));
        jdbc.execute(slice10);
        jdbc.execute(slice10);
        jdbc.execute(upgrade);   // and it does not undo a later one
    }

    private List<String> journal(String invoice, String amount, String igst) {
        JournalEntryEntity journal = accounting.process(UsageInvoiceAccountingEvent.builder()
                .sourceTransactionId("BILLRUN:" + invoice).companyCode("PHOTON_MH").currencyCode("INR")
                .financeProfileId("11").invoiceId(1L)
                .amount(new BigDecimal(amount))
                .cgstAmount(BigDecimal.ZERO).sgstAmount(BigDecimal.ZERO).igstAmount(new BigDecimal(igst))
                .postingDate(LocalDateTime.parse("2026-12-31T23:59:59")).build()).journal();
        return lines(journal);
    }

    private List<String> lines(JournalEntryEntity journal) {
        return jdbc.queryForList("SELECT account_code || ' ' || entry_type || ' ' || amount FROM journal_entry_lines "
                + "WHERE journal_entry_id = ? ORDER BY sort_order", String.class, journal.getId());
    }

    @Test
    void usageAndFeesLeaveUnbilledAndAreNotRevenueAgain() {
        assertThat(journal("BOTH", "847.03", "152.47")).containsExactly("1100 DEBIT 999.50", "1150 CREDIT 847.03", "2230 CREDIT 152.47");
    }

    @Test
    void earnedFeesBecomeRevenueAndCanBeTakenBack() {
        assertThat(earned("338.03", "500.00", false)).containsExactly("1150 DEBIT 838.03", "4200 CREDIT 338.03", "4300 CREDIT 500.00");
        assertThat(earned("96.58", "0", true)).containsExactly("4200 DEBIT 96.58", "1150 CREDIT 96.58");
    }

    private List<String> earned(String monthly, String oneOff, boolean takenBack) {
        return lines(accounting.process(EarnedFeesAccountingEvent.builder().billingAccountId(11L).number(1)
                .companyCode("PHOTON_MH").currencyCode("INR").monthlyFeeAmount(new BigDecimal(monthly))
                .oneOffFeeAmount(new BigDecimal(oneOff)).takenBack(takenBack)
                .postingDate(LocalDateTime.parse("2026-12-31T23:59:59")).build()).journal());
    }
}
