package com.atharva.erp_telecom.finance.persistence.masterdata;


import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "finance_profile", indexes = @Index(name = "ix_finance_profile_customer", columnList = "business_entity_id"))
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class FinanceProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long financeProfileId;

    /* ---------- Ownership ---------- */

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "business_entity_id", nullable = false)
    private BusinessEntity businessEntity;

    /* ---------- Nature ---------- */

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FinanceProfileType profileType; // AR / AP

    /**
     * Human-friendly identifier
     * Example: AR-ENT-INR-001
     */
    @Column(nullable = false, unique = true)
    private String profileCode;

    /* ---------- Accounting Controls ---------- */

    /**
     * Control account used for subledger posting
     * (e.g. Accounts Receivable)
     */
    @Column(nullable = false)
    private Long controlAccountId;

    private String currencyCode; // INR, USD

    /* ---------- Commercial Terms ---------- */

    private Integer paymentTermDays; // Net 30, Net 45

    private BigDecimal creditLimit;

    private Boolean creditCheckRequired = Boolean.FALSE;

    /* ---------- Billing account (V2) ---------- */

    /** Our selling entity that books this account's revenue, e.g. PHOTON_MH. */
    @Column(length = 50)
    private String companyCode;

    /** Day of the month a bill cycle starts (1 to 31), see BillCycle. */
    private Integer billCycleDay;

    /** Customer GSTIN; null for consumers. */
    @Column(length = 15)
    private String gstin;

    /** GST state code of the place of supply; decides CGST+SGST vs IGST. */
    @Column(length = 2)
    private String placeOfSupplyStateCode;

    /* ---------- Status ---------- */

    private Boolean active = Boolean.TRUE;

    /* ---------- Audit ---------- */

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdOn;

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime modifiedOn;
}

