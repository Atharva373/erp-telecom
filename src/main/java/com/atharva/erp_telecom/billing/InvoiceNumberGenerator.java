package com.atharva.erp_telecom.billing;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Invoice numbers from a Postgres sequence, e.g. INV-PHOTON_MH-000001 (KDD-29).
 * A sequence never hands out the same value twice, even to two bill runs at once, and it does not
 * take part in transactions: a rolled-back invoice leaves a gap. GST wants gap-free numbers per
 * financial year, which needs a locked counter table; that is a later change.
 */
@Component
@RequiredArgsConstructor
public class InvoiceNumberGenerator {

    static final String SEQUENCE = "usage_invoice_number_seq";

    private final JdbcTemplate jdbc;

    /** Hibernate does not create free-standing sequences, and there is no Flyway yet. */
    @PostConstruct
    void createSequence() {
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + SEQUENCE);
    }

    public String next(String companyCode) {
        Long n = jdbc.queryForObject("SELECT nextval('" + SEQUENCE + "')", Long.class);
        return "INV-%s-%06d".formatted(companyCode, n);
    }
}
