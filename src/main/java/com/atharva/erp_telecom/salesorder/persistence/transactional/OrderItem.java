package com.atharva.erp_telecom.salesorder.persistence.transactional;

import com.atharva.erp_telecom.salesorder.enums.PlanType;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import com.fasterxml.jackson.annotation.JsonBackReference;
import jakarta.persistence.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "order_items", indexes = @Index(name = "ix_order_items_order", columnList = "order_id"))
@EntityListeners(AuditingEntityListener.class)
public class OrderItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private long orderItemId;

    @Column(nullable = false, updatable = false)
    private String orderLineItemNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id", nullable = false)
    @JsonBackReference
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_id")
    private Product product;

    /** The plan that was sold. NULL only on orders from before slice 6. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "charge_plan_id")
    private ChargePlan chargePlan;

    /** Always 1 since slice 6: one line is one connection (KDD-80). */
    @Column(nullable = false)
    private Integer quantity = 1;

    @Column(nullable = false)
    private BigDecimal price;

    @Column
    private BigDecimal unitPrice = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private PlanType chargePlanType;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contract_id")
    private Contract contract;

    @CreatedDate
    @Column(updatable = false)
    private LocalDateTime createdOn;

    @LastModifiedDate
    private LocalDateTime updatedOn;

    @Column(length = 50)
    private String createdBy;

    @Column(length = 50)
    private String updatedBy;

    // Removed from the Entity layer to the service layer since Entity layers should be just dumb data holders with the least business logic.
    //    @PrePersist
    //    private void generateOrderLineItemNumber() {
    //        if (order != null && order.getOrderNumber() != null) {
    //            int index = (order.getItems() != null ? order.getItems().size() + 1 : 1);
    //            this.orderLineItemNumber = String.format("%s_ITEM_%d", order.getOrderNumber(), index);
    //        } else {
    //            this.orderLineItemNumber = "TEMP_" + System.currentTimeMillis();
    //        }
    //    }

    public String getOrderLineItemNumber() {
        return orderLineItemNumber;
    }

    public void setOrderLineItemNumber(String orderLineItemNumber) {
        this.orderLineItemNumber = orderLineItemNumber;
    }

    public long getOrderItemId() {
        return orderItemId;
    }

    public void setOrderItemId(long orderItemId) {
        this.orderItemId = orderItemId;
    }

    public Order getOrder() {
        return order;
    }

    public void setOrder(Order order) {
        this.order = order;
    }

    public Product getProduct() {
        return product;
    }

    public void setProduct(Product product) {
        this.product = product;
    }

    public ChargePlan getChargePlan() {
        return chargePlan;
    }

    public void setChargePlan(ChargePlan chargePlan) {
        this.chargePlan = chargePlan;
    }

    public Integer getQuantity() {
        return quantity;
    }

    public void setQuantity(Integer quantity) {
        this.quantity = quantity;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public PlanType getChargePlanType() {
        return chargePlanType;
    }

    public void setChargePlanType(PlanType chargePlanType) {
        this.chargePlanType = chargePlanType;
    }

    public Contract getContract() {
        return contract;
    }

    public void setContract(Contract contract) {
        this.contract = contract;
    }

    public LocalDateTime getCreatedOn() {
        return createdOn;
    }

    public void setCreatedOn(LocalDateTime createdOn) {
        this.createdOn = createdOn;
    }

    public LocalDateTime getUpdatedOn() {
        return updatedOn;
    }

    public void setUpdatedOn(LocalDateTime updatedOn) {
        this.updatedOn = updatedOn;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public BigDecimal getUnitPrice() {
        return unitPrice;
    }

    public void setUnitPrice(BigDecimal unitPrice) {
        this.unitPrice = unitPrice;
    }
}
