package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.salesorder.enums.OrderStatus;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Order;
import org.springframework.data.domain.Page;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** Orders without their lines; GET /orders/{id} shows those. */
public record OrderPage(List<Summary> orders, int page, int size, long total) {

    public record Summary(Long orderId, String orderNumber, OrderStatus status, Long customerId,
                          BigDecimal totalAmount, LocalDateTime createdOn) {
    }

    public static OrderPage of(Page<Order> found) {
        return new OrderPage(found.map(o -> new Summary(o.getOrderId(), o.getOrderNumber(), o.getStatus(),
                o.getBusinessEntity().getBusinessEntityId(), o.getTotalAmount(), o.getCreatedOn())).getContent(),
                found.getNumber(), found.getSize(), found.getTotalElements());
    }
}
