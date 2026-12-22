package com.atharva.erp_telecom.reconciliation;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** One reconciliation run. Kept for good: it shows what was known on which day (KDD-43). */
@Getter
@Setter
@Entity
@Table(name = "reconciliation_run")
public class ReconciliationRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Everything used or posted up to the end of this day, in the ledger time zone, is checked. */
    @Column(nullable = false)
    private LocalDate asOf;

    @Column(nullable = false)
    private Instant startedAt;

    private Instant finishedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RunStatus status;

    /** Usage rows in scope, zero-rated ones included. */
    @Column(nullable = false)
    private long usageCount;

    @Column(nullable = false)
    private long zeroRatedCount;

    @Column(nullable = false)
    private long invoiceCount;

    @Column(nullable = false)
    private long errorCount;

    /**
     * Sum of the differences, sign dropped, over all ERROR findings. A size, not a loss: one lost
     * journal shows up in its own check and again in the balance check.
     */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal errorAmount = BigDecimal.ZERO;

    @Column(nullable = false)
    private long warningCount;

    /** Why the run is FAILED; NULL otherwise. */
    @Column(columnDefinition = "text")
    private String failureReason;
}
