package com.atharva.erp_telecom.salesorder.service;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Order numbers from a Postgres sequence, e.g. ORD-000001, like the invoice numbers (KDD-29). Two orders in the
 * same second get different numbers; an order that fails leaves a gap.
 */
@Component
@RequiredArgsConstructor
public class OrderNumberGenerator {

    private static final String ORDER_SEQUENCE = "order_number_seq";

    private final JdbcTemplate jdbc;

    /** Hibernate does not create free-standing sequences, and there is no Flyway yet. */
    @PostConstruct
    void createSequence() {
        jdbc.execute("CREATE SEQUENCE IF NOT EXISTS " + ORDER_SEQUENCE);
    }

    public String nextOrder() {
        return "ORD-%06d".formatted(jdbc.queryForObject("SELECT nextval('" + ORDER_SEQUENCE + "')", Long.class));
    }
}
