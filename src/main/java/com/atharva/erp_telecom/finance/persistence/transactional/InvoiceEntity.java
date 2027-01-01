package com.atharva.erp_telecom.finance.persistence.transactional;

import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.invoicing.enums.InvoiceStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(
        name = "invoice",
        // One usage invoice per billing account and cycle. Order invoices from before slice 6
        // have NULL in both columns, and Postgres treats NULLs as distinct, so they never collide.
        uniqueConstraints = @UniqueConstraint(
                name = "uk_invoice_billing_account_cycle",
                columnNames = {"finance_profile_id", "cycle_end"}
        )
)
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class InvoiceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long invoiceId;

    @Column(nullable = false, unique = true)
    private String invoiceNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "business_entity_id", nullable = false)
    private BusinessEntity businessEntity;

    @OneToMany(mappedBy = "invoiceEntity", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<InvoiceItemEntity> invoiceItemEntities = new ArrayList<>();

    @Column(nullable = false)
    private BigDecimal subTotal = BigDecimal.ZERO;

    @Column(nullable = false)
    private BigDecimal taxTotal = BigDecimal.ZERO;

    @Column(nullable = false)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    @Column(nullable = false)
    private LocalDateTime invoiceDate;

    @Column(nullable = false)
    private LocalDate dueDate;

    // Stored by name: an ordinal column breaks silently when a value is added in the middle.
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private InvoiceStatus status; // e.g., CREATED, PAID, CANCELLED, ISSUED, POSTED

    // ---- Usage invoice fields (slice 2); NULL on order invoices from before slice 6 ----

    /** The billing account (AR FinanceProfile) this invoice bills. */
    @Column(name = "finance_profile_id")
    private Long financeProfileId;

    @Column(length = 50)
    private String companyCode;

    @Column(length = 3)
    private String currencyCode;

    /** First and last day of the bill cycle, both inclusive. */
    @Column(name = "cycle_start")
    private LocalDate cycleStart;

    @Column(name = "cycle_end")
    private LocalDate cycleEnd;

    /** GST split of taxTotal: CGST + SGST for an intra-state supply, IGST for inter-state. */
    @Column(precision = 15, scale = 2)
    private BigDecimal cgstAmount;

    @Column(precision = 15, scale = 2)
    private BigDecimal sgstAmount;

    @Column(precision = 15, scale = 2)
    private BigDecimal igstAmount;

    // ---- As they were when it was issued (slice 15); NULL on older invoices ----

    /** Percent, such as 18. */
    @Column(precision = 6, scale = 3)
    private BigDecimal gstRate;

    /** The state whose GST applies, by its GST code. */
    @Column(length = 2)
    private String placeOfSupply;

    @Embedded
    @AttributeOverride(name = "name", column = @Column(name = "seller_name"))
    @AttributeOverride(name = "address", column = @Column(name = "seller_address", length = 800))
    @AttributeOverride(name = "gstin", column = @Column(name = "seller_gstin", length = 15))
    @AttributeOverride(name = "stateCode", column = @Column(name = "seller_state_code", length = 2))
    private InvoiceParty seller;

    @Embedded
    @AttributeOverride(name = "name", column = @Column(name = "customer_name", length = 511))
    @AttributeOverride(name = "address", column = @Column(name = "customer_address", length = 800))
    @AttributeOverride(name = "gstin", column = @Column(name = "customer_gstin", length = 15))
    @AttributeOverride(name = "stateCode", column = @Column(name = "customer_state_code", length = 2))
    private InvoiceParty customer;

    /** The INVOICE_GENERATED journal, set when the invoice moves to POSTED. */
    private Long journalEntryId;

    /** Date of that journal: normally invoiceDate, a later one when that period had closed (KDD-48). */
    private LocalDateTime postingDate;

    @Column(length = 1000)
    private String remarks;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdOn;

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedOn;

    @Column(length = 100, updatable = false)
    private String createdBy;

    @Column(length = 100)
    private String modifiedBy;

    // --- Helper Methods ---
    public void addItem(InvoiceItemEntity item) {
        invoiceItemEntities.add(item);
        item.setInvoiceEntity(this);
    }
}
