package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.billing.BillRunResult;
import com.atharva.erp_telecom.billing.FeeService;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.billing.BillingAccountRepository;
import com.atharva.erp_telecom.salesorder.dto.TerminationRequest;
import com.atharva.erp_telecom.salesorder.service.SubscriptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Slice 7 step 4: a subscription cannot end on a day before the last one that the customer has an invoice for. */
class FeeTerminationIntegrationTest extends FeeTestBase {

    @TestConfiguration
    static class TwentiethOfFebruary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-02-20T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }

    @Autowired SubscriptionService subscriptions;
    @Autowired FeeService fees;
    @Autowired BillingAccountRepository billingAccounts;

    private void terminate(long id, String end) {
        subscriptions.terminate(id, new TerminationRequest(LocalDate.parse(end), "Moved away"), "test");
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT contract_status FROM contracts WHERE contract_id = ?", String.class, id);
    }

    @Test
    void theLastInvoicedDayIsTheEarliestEndDate() {
        subscription(40, 5, "2026-12-15", "499.00", null);
        bill("2027-01-04");
        assertThatThrownBy(() -> terminate(40, "2027-01-03")).isInstanceOf(ConflictException.class)
                .hasMessage("The monthly fee of C-40 is already invoiced up to 2027-01-04, so that is the earliest end date");
        assertThat(status(40)).isEqualTo("ACTIVE");
        terminate(40, "2027-01-04");
        assertThat(billRun.run(LocalDate.parse("2027-02-04")).invoicesCreated()).isZero();
    }

    @Test
    void afterTheLastInvoiceTheRemainingDaysAreCharged() {
        subscription(41, 7, "2026-12-07", "310.00", null);
        bill("2027-01-06");
        terminate(41, "2027-01-16");
        assertThat(lines(bill("2027-02-06"))).containsExactly("MONTHLY 2027-01-07..2027-01-16 100.00");   // 10 of 31 days
    }

    @Test
    void aOneOffFeeAloneDoesNotLimitTheEndDate() {
        subscription(42, 9, "2026-12-15", null, "500.00");
        bill("2027-01-08");
        terminate(42, "2026-12-15");
        assertThat(status(42)).isEqualTo("TERMINATED");
    }

    @Test
    void aTerminationWaitsForABillRunAndSeesItsInvoice() throws Exception {
        subscription(43, 11, "2026-12-11", "310.00", null);
        bill("2027-01-10");
        FinanceProfile account = billingAccounts.findById(43L).orElseThrow();
        Object result = whileOpen(() -> {
            // What the bill run does in its transaction. Moving the last day stands for saving the next invoice.
            assertThat(fees.due(account, LocalDate.parse("2027-02-10"))).hasSize(1);
            jdbc.update("UPDATE invoice_items SET last_day = '2027-02-10' WHERE contract_id = 43");
        }, () -> {
            terminate(43, "2027-01-20");
            return "ended";
        });
        assertThat(result).isInstanceOf(ConflictException.class);
        assertThat(((ConflictException) result).getMessage()).contains("already invoiced up to 2027-02-10");
    }

    @Test
    void aBillRunWaitsForATerminationAndChargesUpToTheEnd() throws Exception {
        subscription(44, 13, "2026-12-13", "310.00", null);
        Object result = whileOpen(() -> terminate(44, "2026-12-22"), () -> billRun.run(LocalDate.parse("2027-01-12")));
        assertThat(lines(((BillRunResult) result).invoiceNumbers().get(0)))
                .containsExactly("MONTHLY 2026-12-13..2026-12-22 100.00");
    }
}
