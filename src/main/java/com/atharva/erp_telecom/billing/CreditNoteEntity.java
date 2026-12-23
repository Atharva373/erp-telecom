package com.atharva.erp_telecom.billing;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Takes one wrong usage charge and its GST off an issued invoice, which itself never changes (KDD-50).
 * Saved together with its journal, so it has no status. Why it was issued is on the usage correction.
 */
@Getter
@Setter
@Entity
@Table(
        name = "credit_note",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_credit_note_number", columnNames = "credit_note_number"),
                @UniqueConstraint(name = "uk_credit_note_usage", columnNames = "usage_id")
        },
        indexes = @Index(name = "ix_credit_note_invoice", columnList = "invoice_id")
)
public class CreditNoteEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "credit_note_number", nullable = false, updatable = false, length = 64)
    private String creditNoteNumber;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private Long invoiceId;

    /** The mediated_usage version whose charge is credited. */
    @Column(name = "usage_id", nullable = false, updatable = false)
    private Long usageId;

    @Column(nullable = false, updatable = false)
    private Long financeProfileId;

    @Column(nullable = false, updatable = false, length = 50)
    private String companyCode;

    @Column(nullable = false, updatable = false, length = 3)
    private String currencyCode;

    /** The usage charge, without GST. */
    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal cgstAmount;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal sgstAmount;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal igstAmount;

    /** What the customer owes less: amount plus GST. */
    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount;

    /** Date of issue and of the journal. */
    @Column(nullable = false, updatable = false)
    private LocalDateTime postingDate;

    @Column(nullable = false, updatable = false)
    private Long journalEntryId;
}
