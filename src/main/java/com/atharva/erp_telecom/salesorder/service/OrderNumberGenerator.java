package com.atharva.erp_telecom.salesorder.service;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Order and subscription numbers from Postgres sequences, e.g. ORD-000001 and CON-000001, like the invoice numbers
 * (KDD-29). Two orders in the same second get different numbers; an order that fails leaves a gap.
 */
@Component
@RequiredArgsConstructor
public class OrderNumberGenerator {

    private static final String ORDER_SEQUENCE = "order_number_seq";
    private static final String SUBSCRIPTION_SEQUENCE = "contract_number_seq";

    private final JdbcTemplate jdbc;

    /** Hibernate does not create free-standing sequences, and there is no Flyway yet. */
    @PostConstruct
    void createSequences() {
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + ORDER_SEQUENCE);
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + SUBSCRIPTION_SEQUENCE);
    }

    public String nextOrder() {
        return number("ORD", ORDER_SEQUENCE);
    }

    public String nextSubscription() {
        return number("CON", SUBSCRIPTION_SEQUENCE);
    }

    private String number(String prefix, String sequence) {
        return "%s-%06d".formatted(prefix, jdbc.queryForObject("SELECT nextval('" + sequence + "')", Long.class));
    }
}
