package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.invoicing.dto.ChargePlanResponse;
import com.atharva.erp_telecom.salesorder.enums.OrderStatus;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Order;
import com.atharva.erp_telecom.salesorder.persistence.transactional.OrderItem;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** totalAmount is what the plans cost in the first month, before tax and usage. It is not an invoice. */
public record OrderResponse(Long orderId, String orderNumber, OrderStatus status, Long customerId,
                            Long billingAccountId, BigDecimal totalAmount, String remarks, List<Line> lines,
                            LocalDateTime createdOn, String createdBy, LocalDateTime updatedOn, String updatedBy) {

    /** price is the plan's recurring charge plus its one-off charge when the order was placed. */
    public record Line(Long orderLineId, String lineNumber, Long productId, String productCode, String productName,
                       ChargePlanResponse chargePlan, BigDecimal price) {

        static Line of(OrderItem i) {
            return new Line(i.getOrderItemId(), i.getOrderLineItemNumber(), i.getProduct().getProductId(),
                    i.getProduct().getProductCode(), i.getProduct().getProductName(),
                    // Orders from before slice 6 did not keep their plan.
                    i.getChargePlan() == null ? null : ChargePlanResponse.of(i.getChargePlan()), i.getPrice());
        }
    }

    public static OrderResponse of(Order o) {
        return new OrderResponse(o.getOrderId(), o.getOrderNumber(), o.getStatus(),
                o.getBusinessEntity().getBusinessEntityId(),
                o.getFinanceProfile() == null ? null : o.getFinanceProfile().getFinanceProfileId(),
                o.getTotalAmount(), o.getRemarks(), o.getItems().stream().map(Line::of).toList(),
                o.getCreatedOn(), o.getCreatedBy(), o.getUpdatedOn(), o.getUpdatedBy());
    }
}
