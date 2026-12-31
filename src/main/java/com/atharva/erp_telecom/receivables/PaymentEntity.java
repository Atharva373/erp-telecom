package com.atharva.erp_telecom.receivables;

import com.atharva.erp_telecom.invoicing.enums.PaymentMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Money that a customer paid on a billing account. Saved together with its journal and never changed or deleted;
 * a wrong or returned payment is reversed. Which invoices it pays is in payment_allocation.
 */
@Getter
@Setter
@Entity
@Table(
        name = "payment",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_payment_number", columnNames = "payment_number"),
                @UniqueConstraint(name = "uk_payment_active_reference", columnNames = "active_reference")
        },
        indexes = @Index(name = "ix_payment_billing_account", columnList = "finance_profile_id")
)
public class PaymentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_number", nullable = false, updatable = false, length = 64)
    private String paymentNumber;

    @Column(name = "finance_profile_id", nullable = false, updatable = false)
    private Long financeProfileId;

    @Column(nullable = false, updatable = false, length = 50)
    private String companyCode;

    @Column(nullable = false, updatable = false, length = 3)
    private String currencyCode;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private PaymentMethod method;

    /** What identifies the payment outside this system, e.g. the UPI or cheque number. */
    @Column(nullable = false, updatable = false, length = 100)
    private String reference;

    /**
     * method:reference while the payment counts, NULL once it is reversed. Unique, so a payment is never booked
     * twice, while a returned cheque can be presented again with the same number.
     */
    @Column(name = "active_reference", length = 130)
    private String activeReference;

    /** The day the money arrived. */
    @Column(nullable = false, updatable = false)
    private LocalDate receivedOn;

    /** Date of the journal: receivedOn, or a later one when that period had closed (KDD-48). */
    @Column(nullable = false, updatable = false)
    private LocalDateTime postingDate;

    @Column(nullable = false, updatable = false)
    private Long journalEntryId;

    @Column(length = 500, updatable = false)
    private String note;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdOn;

    @Column(length = 100, updatable = false)
    private String createdBy;

    /** Date of the reversal journal. NULL while the payment counts. */
    private LocalDateTime reversedOn;

    private Long reversalJournalEntryId;

    @Column(length = 500)
    private String reversalReason;

    @Column(length = 100)
    private String reversedBy;

    public boolean isReversed() {
        return reversedOn != null;
    }

    /** What the payment can pay: nothing once it is reversed. */
    public BigDecimal usableAmount() {
        return isReversed() ? BigDecimal.ZERO : amount;
    }
}
