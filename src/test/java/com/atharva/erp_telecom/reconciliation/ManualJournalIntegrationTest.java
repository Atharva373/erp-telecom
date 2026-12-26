package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.accounting.dto.ManualJournalRequest;
import com.atharva.erp_telecom.accounting.service.ManualJournalService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Slice 9 step 6: rent and capital, entered by a person. Today is 20 February 2027. */
@AutoConfigureMockMvc
@WithMockUser(username = "clerk", roles = "FINANCE")
class ManualJournalIntegrationTest extends ReportTestBase {

    @Autowired MockMvc mvc;
    @Autowired ManualJournalService service;

    private ResultActions enter(String voucher, String date, String lines) throws Exception {
        return mvc.perform(post("/journals").contentType(MediaType.APPLICATION_JSON).content("""
                {"companyCode": "PHOTON_MH", "voucherNumber": "%s", "date": "%s", "reason": "Office rent", "lines": [%s]}
                """.formatted(voucher, date, lines)));
    }

    private static String lines(String debitAccount, String debit, String creditAccount, String credit) {
        return "{\"accountCode\": \"%s\", \"debit\": %s}, {\"accountCode\": \"%s\", \"credit\": %s}"
                .formatted(debitAccount, debit, creditAccount, credit);
    }

    private static final String RENT = lines("5100", "2000.00", "1010", "2000.00");

    private static int id(ResultActions answer) throws Exception {
        return JsonPath.read(answer.andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions reverse(int id) throws Exception {
        return mvc.perform(post("/journals/" + id + "/reverse").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"Wrong month\"}"));
    }

    private long count(String voucher) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE source_transaction_id = ?", Long.class, voucher);
    }

    @Test
    void aVoucherIsBookedOnce() throws Exception {
        ResultActions first = enter("r-1", "2027-01-15", RENT).andExpect(status().isCreated())
                .andExpect(jsonPath("$.event").value("MANUAL_JOURNAL")).andExpect(jsonPath("$.source").value("R-1"))
                .andExpect(jsonPath("$.description").value("Office rent")).andExpect(jsonPath("$.createdBy").value("clerk"))
                .andExpect(jsonPath("$.total").value(2000.0)).andExpect(jsonPath("$.lines[0].accountName").value("Office Rent"));
        enter("R-1", "2027-01-15", RENT).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id(first)));
        enter("R-1", "2027-01-16", RENT).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("R-1 is already journal")));
        enter("R-1", "2027-01-15", lines("5100", "2001.00", "1010", "2001.00")).andExpect(status().isConflict());
        assertThat(count("R-1")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT fiscal_year || '-' || posting_period FROM journal_entries WHERE id = ?",
                String.class, id(first))).isEqualTo("2027-1");
    }

    @Test
    void sentTwiceAtTheSameMomentItIsStillOneJournal() {
        ManualJournalRequest request = new ManualJournalRequest("PHOTON_MH", "R-2", LocalDate.parse("2027-01-15"), "Rent",
                List.of(new ManualJournalRequest.Line("5100", BigDecimal.TEN, null), new ManualJournalRequest.Line("1010", null, BigDecimal.TEN)));
        List<CompletableFuture<Long>> all = Stream.generate(() -> CompletableFuture.supplyAsync(() -> service.enter(request, "test").journal().id()))
                .limit(4).toList();
        assertThat(all.stream().map(CompletableFuture::join).distinct()).hasSize(1);
        assertThat(count("R-2")).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"1100", "1150", "4100", "4200", "4300"})
    void theAccountsOfBillingAreRefused(String account) throws Exception {
        enter("B-" + account, "2027-01-15", lines("1010", "5.00", account, "5.00")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString(account)));
        assertThat(count("B-" + account)).isZero();
    }

    @Test
    void aWrongJournalIsRefusedWithAReason() throws Exception {
        enter("W-1", "2027-01-15", lines("5100", "10.00", "1010", "9.99")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Debit 10.00 and credit 9.99 are not equal"));
        enter("W-2", "2027-01-15", "{\"accountCode\": \"5100\", \"debit\": 5, \"credit\": 5}, {\"accountCode\": \"1010\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Line 1 needs either a debit or a credit"));
        enter("W-3", "2027-01-15", "{\"accountCode\": \"5100\", \"debit\": 5}").andExpect(status().isBadRequest());
        enter("W-4", "2027-01-15", lines("5100", "-5", "1010", "-5")).andExpect(status().isBadRequest());
        enter("W-5", "2027-01-15", lines("5100", "5.001", "1010", "5.001")).andExpect(status().isBadRequest());
        enter("W-6", "2027-01-15", lines("7777", "5", "1010", "5")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account 7777 does not exist"));
        enter("W-7", "2027-02-21", RENT).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("in the future")));
        enter("W-8", "2025-12-31", RENT).andExpect(status().isConflict());       // before the accounts exist
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE source_transaction_id LIKE 'W-%'", Long.class)).isZero();
    }

    @Test
    void aClosedMonthTakesNoJournal() throws Exception {
        jdbc.update("UPDATE posting_periods SET status = 'CLOSED' WHERE id = 1");
        try {
            enter("C-1", "2026-12-31", RENT).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(containsString("cannot be booked on 2026-12-31")));
        } finally {
            jdbc.update("UPDATE posting_periods SET status = 'OPEN' WHERE id = 1");
        }
    }

    @Test
    void aJournalIsTakenBackByASecondOne() throws Exception {
        int journal = id(enter("R-3", "2027-01-15", RENT).andExpect(status().isCreated()));
        ResultActions answer = reverse(journal).andExpect(status().isOk());
        int reversal = JsonPath.read(answer.andReturn().getResponse().getContentAsString(), "$.reversalId");
        reverse(journal).andExpect(status().isOk()).andExpect(jsonPath("$.reversalId").value(reversal));
        assertThat(count("R-3")).isEqualTo(2);

        mvc.perform(get("/journals/" + reversal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reversalOf").value(journal)).andExpect(jsonPath("$.date").value("2027-02-20"))
                .andExpect(jsonPath("$.description").value("Wrong month"))
                .andExpect(jsonPath("$.lines[0].accountCode").value("5100")).andExpect(jsonPath("$.lines[0].credit").value(2000.0));
        reverse(reversal).andExpect(status().isConflict());
        // The voucher number stays used
        enter("R-3", "2027-01-15", RENT).andExpect(status().isOk()).andExpect(jsonPath("$.reversalId").value(reversal));
    }

    @Test
    void aJournalOfBillingCannotBeReversedHere() throws Exception {
        int usage = jdbc.queryForObject("SELECT MIN(id) FROM journal_entries WHERE event_type = 'UNBILLED_REVENUE_ACCRUED'", Integer.class);
        reverse(usage).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(containsString("not entered by hand")));
        reverse(999999).andExpect(status().isNotFound());
    }

    @Test
    void theReconciliationStaysClean() throws Exception {
        enter("R-4", "2026-12-20", RENT).andExpect(status().isCreated());
        assertThat(findings("2026-12-31")).isEmpty();
    }

    @Test
    @WithMockUser(roles = "AUDITOR")
    void anAuditorLooksButDoesNotBook() throws Exception {
        int journal = jdbc.queryForObject("SELECT MIN(id) FROM journal_entries", Integer.class);
        mvc.perform(get("/journals/" + journal)).andExpect(status().isOk());
        enter("A-1", "2027-01-15", RENT).andExpect(status().isForbidden());
        reverse(journal).andExpect(status().isForbidden());
    }
}
