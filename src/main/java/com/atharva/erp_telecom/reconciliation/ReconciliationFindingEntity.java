package com.atharva.erp_telecom.reconciliation;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** One record that failed one check in one run. Never edited. */
@Getter
@Setter
@Entity
@Table(
        name = "reconciliation_finding",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_reconciliation_finding_record",
                columnNames = {"run_id", "check_code", "record_ref"}
        )
)
public class ReconciliationFindingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", nullable = false)
    private ReconciliationRunEntity run;

    @Enumerated(EnumType.STRING)
    @Column(name = "check_code", nullable = false, length = 40)
    private CheckCode checkCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Severity severity;

    /** What is wrong: usage:SOURCE:eventId, invoice:number, journal:id, rejected:id or account:id. */
    @Column(name = "record_ref", nullable = false, length = 200)
    private String recordRef;

    /** Same type as journal_entries.finance_profile_id; NULL when the record has no billing account. */
    @Column(length = 50)
    private String billingAccountId;

    /** Expected and actual amounts; both NULL when the finding is not about an amount. */
    @Column(precision = 19, scale = 2)
    private BigDecimal expectedAmount;

    @Column(precision = 19, scale = 2)
    private BigDecimal actualAmount;

    @Column(nullable = false, columnDefinition = "text")
    private String message;

    /** Actual minus expected; NULL when the finding is not about an amount. */
    public BigDecimal difference() {
        return expectedAmount == null || actualAmount == null ? null : actualAmount.subtract(expectedAmount);
    }
}
