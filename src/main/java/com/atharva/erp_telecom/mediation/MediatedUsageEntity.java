package com.atharva.erp_telecom.mediation;

import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;

/**
 * One row per version of each usage record ever accepted. A record starts as version 1; a correction adds
 * the next version and leaves the old one REVERSED (KDD-53), so at most the newest version is charged.
 *
 * The unique key (source_system, source_event_id, version) is the mediation dedupe: a second insert of
 * the same record fails in the database, whatever the Java code checked before.
 */
@Getter
@Setter
@Entity
@Table(
        name = "mediated_usage",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_mediated_usage_source",
                columnNames = {"source_system", "source_event_id", "version"}
        ),
        indexes = {
                @Index(name = "ix_mediated_usage_status", columnList = "status"),
                // The bill run's lookup: POSTED, not yet billed, for one billing account.
                @Index(name = "ix_mediated_usage_billing", columnList = "finance_profile_id, status, billed_invoice_id")
        }
)
public class MediatedUsageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source_system", nullable = false, length = 64)
    private String sourceSystem;

    @Column(name = "source_event_id", nullable = false, length = 64)
    private String sourceEventId;

    // The default lets Hibernate add the column to a table that already has rows; those are version 1.
    @ColumnDefault("1")
    @Column(nullable = false)
    private int version = 1;

    /** SHA-256 of the business fields; detects "same key, different payload". */
    @Column(nullable = false, length = 64)
    private String payloadHash;

    @Column(nullable = false)
    private int payloadMismatchCount = 0;

    @Column(nullable = false, length = 50)
    private String companyCode;

    @Column(nullable = false, length = 64)
    private String subscriberId;

    @Column(nullable = false)
    private Long contractId;

    @Column(nullable = false)
    private Long financeProfileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private UsageType usageType;

    /** As received from the source. */
    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private UsageUnit unit;

    /** Quantity converted to the usage type's canonical unit; this is what was rated. */
    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal ratedQuantity;

    @Column(nullable = false)
    private Instant occurredAt;

    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal ratePerUnit;

    /** The price entry ratePerUnit came from. NULL only on usage older than the price table that matched no price. */
    private Long usageRateId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currencyCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private MediationStatus status;

    private Long journalEntryId;

    /** Date of the journal: normally the usage date, a later one when that period had closed (KDD-48). */
    private LocalDateTime postingDate;

    /** Date the charge was taken back; only on REVERSED rows. */
    private LocalDateTime reversedOn;

    /** The invoice that billed this usage; NULL until the bill run picks it up. */
    @Column(name = "billed_invoice_id")
    private Long billedInvoiceId;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdOn;

    @UpdateTimestamp
    private LocalDateTime modifiedOn;
}
