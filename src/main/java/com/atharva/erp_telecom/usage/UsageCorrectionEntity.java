package com.atharva.erp_telecom.usage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Who changed which charge, and why. Never edited. A version can be corrected or cancelled only once. */
@Getter
@Setter
@Entity
@Table(
        name = "usage_correction",
        uniqueConstraints = @UniqueConstraint(name = "uk_usage_correction_old", columnNames = "old_usage_id")
)
public class UsageCorrectionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The mediated_usage row that was reversed. */
    @Column(name = "old_usage_id", nullable = false, updatable = false)
    private Long oldUsageId;

    /** The row that replaced it; NULL when the charge was cancelled. */
    @Column(updatable = false)
    private Long newUsageId;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String reason;

    @Column(nullable = false, updatable = false)
    private String correctedBy;

    @Column(nullable = false, updatable = false)
    private Instant correctedOn;
}
