package com.atharva.erp_telecom.mediation;

import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * A version of a usage event that differs from the one we charged. The first version stays charged until a
 * person decides (KDD-49), because a resend does not prove which version is right.
 *
 * Unique on event and content: the same version arriving again adds nothing, and does not reopen a decision.
 * The content columns are NULL only for conflicts from before this table existed, when just a counter was kept.
 */
@Getter
@Setter
@Entity
@Table(
        name = "usage_conflict",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_usage_conflict_version",
                columnNames = {"source_system", "source_event_id", "payload_hash"}
        ),
        indexes = @Index(name = "ix_usage_conflict_status", columnList = "status")
)
public class UsageConflictEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source_system", nullable = false, length = 64)
    private String sourceSystem;

    @Column(name = "source_event_id", nullable = false, length = 64)
    private String sourceEventId;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(length = 64)
    private String companyCode;

    @Column(length = 64)
    private String subscriberId;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private UsageType usageType;

    @Column(precision = 19, scale = 6)
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private UsageUnit unit;

    private Instant occurredAt;

    @Column(nullable = false)
    private Instant receivedOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ConflictStatus status;

    private Instant decidedOn;

    private String decidedBy;

    @Column(columnDefinition = "text")
    private String decisionReason;
}
