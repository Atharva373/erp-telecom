package com.atharva.erp_telecom.invoicing.persistence.masterdata;


import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import com.atharva.erp_telecom.invoicing.enums.BillingCycle;
import com.atharva.erp_telecom.salesorder.enums.PlanType;
import com.fasterxml.jackson.annotation.JsonBackReference;
import jakarta.persistence.*;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.*;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "charge_plan")
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
public class ChargePlan {

    @Getter
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long chargePlanId;

    // Although the entire product is being used here as a field, the JoinColumn annotation ensures that a
    // foreign key 'product_id' is used as a reference instead of the entire entity

    // NOTE: For avoiding infinite nested recursion and referencing, we will use the annotation @JsonBackReference
    // Managing back reference to the product using this annotation.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id",nullable = false)
    @JsonBackReference
    private Product product;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PlanType planType;     // PREPAID or POSTPAID

    @Column(precision = 10, scale = 2)
    private BigDecimal recurringCharge;     // For Postpaid: This is the base price for a postpaid plan even when there is no usage by the user.
                                            // For Prepaid: This is the amount paid for the subscription.
    private BigDecimal oneOffCharge;            // OneOff charges are applied for certain products where there is a
                                            // product/service for which the subscriber will pay for only once e.g. A modem for internet usage.
    @Column(precision = 19, scale = 6)
    private BigDecimal ratePerUnit;             // Price per canonical unit (second / MB / SMS) for usage.

    private boolean isDefault = false;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BillingCycle billingCycle;    // Describes when the items are billed and invoiced.

    private Integer validityDays;    // Describes the validity of the product in days

    @Column(nullable = false, length = 10)
    private String currency;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdOn;

    @LastModifiedDate
    @Column(nullable = false)
    private LocalDateTime updatedOn;
}
