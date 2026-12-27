package com.atharva.erp_telecom.billing;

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
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A part of a fee that became revenue. Rows are only added: when the days of a part change after it was booked, one
 * more row with the same first day has the new last day and the difference, which can be negative. When no day is
 * left, the last day is the day before the first.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(
        name = "earned_fee",
        indexes = {
                @Index(name = "ix_earned_fee_contract", columnList = "contract_id"),
                @Index(name = "ix_earned_fee_account", columnList = "finance_profile_id")
        }
)
public class EarnedFeeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "contract_id", nullable = false, updatable = false)
    private Long contractId;

    /** The billing account. */
    @Column(name = "finance_profile_id", nullable = false, updatable = false)
    private Long financeProfileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "fee_type", nullable = false, updatable = false)
    private FeeType feeType;

    @Column(name = "first_day", nullable = false, updatable = false)
    private LocalDate firstDay;

    @Column(name = "last_day", nullable = false, updatable = false)
    private LocalDate lastDay;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(name = "posting_date", nullable = false, updatable = false)
    private LocalDateTime postingDate;

    @Column(name = "journal_entry_id", nullable = false, updatable = false)
    private Long journalEntryId;

    @Column(name = "created_on", nullable = false, updatable = false)
    private LocalDateTime createdOn;

    EarnedFeeEntity(Long contractId, Long financeProfileId, FeeType feeType, LocalDate firstDay, LocalDate lastDay,
                    BigDecimal amount, LocalDateTime postingDate, Long journalEntryId, LocalDateTime createdOn) {
        this.contractId = contractId;
        this.financeProfileId = financeProfileId;
        this.feeType = feeType;
        this.firstDay = firstDay;
        this.lastDay = lastDay;
        this.amount = amount;
        this.postingDate = postingDate;
        this.journalEntryId = journalEntryId;
        this.createdOn = createdOn;
    }
}
