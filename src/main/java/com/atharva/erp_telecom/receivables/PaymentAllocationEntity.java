package com.atharva.erp_telecom.receivables;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * An amount of a payment that pays an invoice. Rows are only added: setting money free is a row with a negative
 * amount. So the sum up to a day says what was paid on that day, also later.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(
        name = "payment_allocation",
        indexes = {
                @Index(name = "ix_payment_allocation_payment", columnList = "payment_id"),
                @Index(name = "ix_payment_allocation_invoice", columnList = "invoice_id")
        }
)
public class PaymentAllocationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private Long paymentId;

    @Column(name = "invoice_id", nullable = false, updatable = false)
    private Long invoiceId;

    @Column(nullable = false, updatable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false)
    private LocalDateTime allocatedOn;

    public PaymentAllocationEntity(Long paymentId, Long invoiceId, BigDecimal amount, LocalDateTime allocatedOn) {
        this.paymentId = paymentId;
        this.invoiceId = invoiceId;
        this.amount = amount;
        this.allocatedOn = allocatedOn;
    }
}
