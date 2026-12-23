package com.atharva.erp_telecom.rating;

import com.atharva.erp_telecom.usage.UsageType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * The price of one usage type on one charge plan, from a start date until the next price starts. There is no
 * end date, so prices can never overlap or leave a gap between them.
 *
 * Rows are only added, never changed. A wrong entry is replaced by a newer one with the same start date.
 */
@Getter
@Setter
@Entity
@Immutable
@Table(
        name = "usage_rate",
        indexes = @Index(name = "ix_usage_rate_lookup", columnList = "charge_plan_id, usage_type, effective_from")
)
public class UsageRateEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "charge_plan_id", nullable = false)
    private Long chargePlanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "usage_type", nullable = false, length = 10)
    private UsageType usageType;

    /** Price per canonical unit: second, MB or SMS. Zero means free. */
    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal ratePerUnit;

    /** First day of the price, in the ledger time zone. */
    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(nullable = false)
    private String createdBy;

    @Column(nullable = false)
    private Instant createdOn;
}
