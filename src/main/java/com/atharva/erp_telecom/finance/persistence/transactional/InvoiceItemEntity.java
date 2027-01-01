package com.atharva.erp_telecom.finance.persistence.transactional;

import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import com.atharva.erp_telecom.finance.persistence.masterdata.TaxEntity;
import com.fasterxml.jackson.annotation.JsonBackReference;
import com.atharva.erp_telecom.billing.FeeType;
import com.atharva.erp_telecom.usage.UsageType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "invoice_items",
        // A fee is charged once: two bill runs cannot both add the same line. NULL on usage lines, which never clash.
        uniqueConstraints = @UniqueConstraint(
                name = "uk_invoice_items_fee",
                columnNames = {"contract_id", "fee_type", "first_day"}
        ),
        indexes = @Index(name = "ix_invoice_items_invoice", columnList = "invoice_id")
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class InvoiceItemEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long invoiceItemId;

    @Column(nullable = false, unique = true)
    private String invoiceItemNumber; // e.g., INV_10000001_ITEM_1

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "invoice_id")
    @JsonBackReference
    private InvoiceEntity invoiceEntity;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tax_id")
    private TaxEntity taxEntity;

    /** The SAC of the service; NULL on invoices from before slice 15. */
    @Column(length = 6)
    private String serviceCode;

    @Column(nullable = false)
    private Integer quantity    ;

    /** Price per canonical unit on a usage line, which can have 6 decimals. */
    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal unitPrice;

    @Column(nullable = false)
    private BigDecimal baseAmount;

    @Column(nullable = false)
    private BigDecimal taxAmount;

    @Column(nullable = false)
    private BigDecimal totalAmount;

    @Column
    private String additionalInfo;

    // ---- Usage line fields (slice 2) ----
    // For a usage line, quantity = number of usage records and usageQuantity = their summed
    // quantity in the usage type's canonical unit (seconds, MB, count).

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private UsageType usageType;

    @Column(precision = 19, scale = 6)
    private BigDecimal usageQuantity;

    // ---- Fee line fields (slice 7) ----
    // For a fee line, quantity = 1, unitPrice = the plan's whole fee and baseAmount = what was charged for the days
    // from firstDay to lastDay, both included.

    @Column(name = "contract_id")
    private Long contractId;

    @Enumerated(EnumType.STRING)
    @Column(name = "fee_type", length = 10)
    private FeeType feeType;

    @Column(name = "first_day")
    private LocalDate firstDay;

    private LocalDate lastDay;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdOn;

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedOn;

    @PrePersist
    @PreUpdate
    public void prePersist() {
        if (baseAmount == null) baseAmount = BigDecimal.ZERO;
    }

}
