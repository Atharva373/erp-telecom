package com.atharva.erp_telecom.billing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Billing account and payment numbers from Postgres sequences, e.g. BA-PHOTON_MH-000001 (KDD-29). A sequence never hands
 * out the same value twice, but something that fails leaves a gap. Invoices may not have gaps, see {@link DocumentNumbers}.
 */
@Component
@RequiredArgsConstructor
public class AccountNumberGenerator {

    static final String BILLING_ACCOUNT_SEQUENCE = "billing_account_number_seq";
    static final String PAYMENT_SEQUENCE = "payment_number_seq";

    private final JdbcTemplate jdbc;

    public String nextBillingAccount(String companyCode) {
        return number("BA", companyCode, BILLING_ACCOUNT_SEQUENCE);
    }

    public String nextPayment(String companyCode) {
        return number("PAY", companyCode, PAYMENT_SEQUENCE);
    }

    private String number(String prefix, String companyCode, String sequence) {
        Long n = jdbc.queryForObject("SELECT nextval('" + sequence + "')", Long.class);
        return "%s-%s-%06d".formatted(prefix, companyCode, n);
    }
}
