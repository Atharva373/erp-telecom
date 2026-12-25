package com.atharva.erp_telecom.billing;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Invoice, credit note, billing account and payment numbers from Postgres sequences, e.g. INV-PHOTON_MH-000001,
 * CN-PHOTON_MH-000001 and BA-PHOTON_MH-000001 (KDD-29).
 * A sequence never hands out the same value twice, even to two bill runs at once, and it does not
 * take part in transactions: a rolled-back invoice leaves a gap. GST wants gap-free numbers per
 * financial year, which needs a locked counter table; that is a later change.
 */
@Component
@RequiredArgsConstructor
public class InvoiceNumberGenerator {

    static final String SEQUENCE = "usage_invoice_number_seq";
    static final String CREDIT_NOTE_SEQUENCE = "credit_note_number_seq";
    static final String BILLING_ACCOUNT_SEQUENCE = "billing_account_number_seq";
    static final String PAYMENT_SEQUENCE = "payment_number_seq";

    private final JdbcTemplate jdbc;

    /** Hibernate does not create free-standing sequences, and there is no Flyway yet. */
    @PostConstruct
    void createSequences() {
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + SEQUENCE);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + CREDIT_NOTE_SEQUENCE);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + BILLING_ACCOUNT_SEQUENCE);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + PAYMENT_SEQUENCE);
    }

    public String next(String companyCode) {
        return number("INV", companyCode, SEQUENCE);
    }

    public String nextCreditNote(String companyCode) {
        return number("CN", companyCode, CREDIT_NOTE_SEQUENCE);
    }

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
