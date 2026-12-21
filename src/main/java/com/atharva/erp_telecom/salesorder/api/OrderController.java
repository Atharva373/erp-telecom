package com.atharva.erp_telecom.salesorder.api;


import com.atharva.erp_telecom.salesorder.dto.OrderCheckoutRequest;
import com.atharva.erp_telecom.salesorder.dto.OrderResponse;
import com.atharva.erp_telecom.salesorder.enums.OrderStatus;
import com.atharva.erp_telecom.salesorder.service.OrderService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    // ---------------------------
    // 🛒 CREATE / CHECKOUT ORDER
    // ---------------------------
    // Anything other than a bad request goes to GlobalExceptionHandler, which logs it and returns a plain 500.
    @PostMapping("/checkout")
    public ResponseEntity<?> createOrder(@RequestBody OrderCheckoutRequest orderCheckoutRequest) {
        try {
            OrderResponse response = orderService.createOrder(orderCheckoutRequest);
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body("Invalid request: " + e.getMessage());
        }
    }


    // ---------------------------
    // 📄 GET ALL ORDERS
    // ---------------------------
    @GetMapping
    public ResponseEntity<List<OrderResponse>> getAllOrders() {
        List<OrderResponse> responseList = orderService.getAllOrders();
        if (responseList.isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(responseList);
    }

    // ---------------------------
    // 🔍 GET ORDER BY ID
    // ---------------------------
    @GetMapping("/{orderId}")
    public ResponseEntity<?> getOrderById(@PathVariable Long orderId) {
        Optional<OrderResponse> optionalOrder = orderService.getOrderById(orderId);
        if (optionalOrder.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body("Order not found with ID: " + orderId);
        }
        return ResponseEntity.ok(optionalOrder.get());
    }


    // ---------------------------
    // 🔄 UPDATE ORDER STATUS
    // ---------------------------

    // Changing an order's status drives billing and accounting, so only an ADMIN may do it.
    @PreAuthorize("hasRole('ADMIN')")
    @PatchMapping("/{orderId}/status")
    public ResponseEntity<?> updateOrderStatus(
            @PathVariable Long orderId,
            @RequestParam OrderStatus status
    ) {
        String updateStatusMessage = orderService.updateOrderStatus(orderId,status);
        return ResponseEntity.ok(updateStatusMessage);
    }

    // ---------------------------
    // 🗑 DELETE ORDER
    // ---------------------------
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{orderId}")
    public ResponseEntity<?> deleteOrder(@PathVariable Long orderId) {
        if (!orderService.deleteOrder(orderId)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body("Order not found with ID: " + orderId);
        }
        return ResponseEntity.ok("Order deleted successfully.");
    }

}
