package com.atharva.erp_telecom.security;

import com.atharva.erp_telecom.accounting.api.PostingPeriodPolicyController;
import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.service.PostingPeriodPolicyService;
import com.atharva.erp_telecom.billing.BillRunService;
import com.atharva.erp_telecom.billing.CreditNoteRepository;
import com.atharva.erp_telecom.receivables.PaymentAllocationRepository;
import com.atharva.erp_telecom.billing.DevBillingController;
import com.atharva.erp_telecom.finance.api.CurrencyController;
import com.atharva.erp_telecom.finance.service.CurrencyService;
import com.atharva.erp_telecom.iam.service.UserService;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real security chain (SecurityConfig, JWT filter, method security) in front of the controllers, services mocked:
 * /dev/** is ADMIN-only, and invalid request bodies are answered 400 with the failing fields.
 */
@WebMvcTest(
        controllers = {DevBillingController.class, CurrencyController.class, PostingPeriodPolicyController.class},
        properties = {
                "photon.dev.endpoints.enabled=true",
                "security.jwt.secret=hardening-web-test-key-hardening-web-test-key-hardening-web-test-key"
        })
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, JwtUtils.class})
class HardeningWebTest {

    @Autowired MockMvc mvc;
    @Autowired JwtUtils jwtUtils;

    @MockitoBean UserService userService;
    @MockitoBean BillRunService billRunService;
    @MockitoBean InvoiceRepository invoiceRepository;
    @MockitoBean CreditNoteRepository creditNoteRepository;
    @MockitoBean PaymentAllocationRepository paymentAllocationRepository;
    @MockitoBean JournalEntryRepository journalEntryRepository;
    @MockitoBean CurrencyService currencyService;
    @MockitoBean PostingPeriodPolicyService postingPeriodPolicyService;

    private String tokenFor(String username, String role) {
        UserDetails user = User.withUsername(username).password("x").roles(role).build();
        when(userService.loadUserByUsername(username)).thenReturn(user);
        return "Bearer " + jwtUtils.generateToken(user);
    }

    @Test
    void plainUserCannotRunTheBillRun() throws Exception {
        mvc.perform(post("/dev/billing/runs").param("runDate", "2026-12-31")
                        .header("Authorization", tokenFor("user1", "USER")))
                .andExpect(status().isForbidden());

        verify(billRunService, never()).run(any(LocalDate.class));
    }

    @Test
    void adminCanRunTheBillRun() throws Exception {
        mvc.perform(post("/dev/billing/runs").param("runDate", "2026-12-31")
                        .header("Authorization", tokenFor("admin1", "ADMIN")))
                .andExpect(status().isOk());

        verify(billRunService).run(LocalDate.parse("2026-12-31"));
    }

    @Test
    void invalidCurrencyIsRejectedBeforeTheService() throws Exception {
        mvc.perform(post("/masterdata/finance/accounting/currencies")
                        .header("Authorization", tokenFor("admin2", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"currencyCode\":\"inr\",\"currencyName\":\"\",\"decimalPlaces\":9}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"));

        verify(currencyService, never()).create(any());
    }

    @Test
    void policyBodyCannotCarryAnIdOrNegativeValues() throws Exception {
        mvc.perform(post("/masterdata/finance/accounting/posting-period-policy")
                        .header("Authorization", tokenFor("admin3", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":1,\"hardLockAfterDays\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.companyCode").exists())
                .andExpect(jsonPath("$.fieldErrors.effectiveFrom").exists())
                .andExpect(jsonPath("$.fieldErrors.hardLockAfterDays").exists());

        verify(postingPeriodPolicyService, never()).create(any());
    }
}
