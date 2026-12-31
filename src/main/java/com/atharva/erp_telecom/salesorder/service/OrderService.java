package com.atharva.erp_telecom.salesorder.service;

import com.atharva.erp_telecom.billing.BillingAccountRepository;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.OrderNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;
import com.atharva.erp_telecom.invoicing.enums.FinanceProfileType;
import com.atharva.erp_telecom.invoicing.persistence.masterdata.ChargePlan;
import com.atharva.erp_telecom.salesorder.dto.OrderPage;
import com.atharva.erp_telecom.salesorder.dto.OrderRequest;
import com.atharva.erp_telecom.salesorder.dto.OrderResponse;
import com.atharva.erp_telecom.salesorder.enums.OrderStatus;
import com.atharva.erp_telecom.salesorder.enums.OrderType;
import com.atharva.erp_telecom.salesorder.enums.PlanType;
import com.atharva.erp_telecom.salesorder.persistence.masterdata.Product;
import com.atharva.erp_telecom.salesorder.persistence.repository.OrderRepository;
import com.atharva.erp_telecom.salesorder.persistence.repository.ProductRepository;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Order;
import com.atharva.erp_telecom.salesorder.persistence.transactional.OrderItem;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** An order records what was sold. It makes no invoice and no subscription: activation starts the service (KDD-79). */
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orders;
    private final BillingAccountRepository billingAccounts;
    private final ProductRepository products;
    private final OrderNumberGenerator numbers;

    @Transactional
    public OrderResponse create(OrderRequest request, String by) {
        FinanceProfile account = billingAccounts.findById(request.billingAccountId())
                .filter(a -> a.getProfileType() == FinanceProfileType.AR)
                .filter(a -> a.getBusinessEntity().getBusinessEntityId().equals(request.customerId()))
                .orElseThrow(() -> new InvalidRequestException("Customer " + request.customerId()
                        + " has no billing account " + request.billingAccountId()));
        if (!Boolean.TRUE.equals(account.getActive())) {
            throw new InvalidRequestException("Billing account " + request.billingAccountId() + " is not active");
        }

        Order order = new Order();
        order.setOrderNumber(numbers.nextOrder());
        order.setBusinessEntity(account.getBusinessEntity());
        order.setFinanceProfile(account);
        order.setOrderType(OrderType.POSTPAID);
        order.setRemarks(request.remarks());
        order.setCreatedBy(by);
        order.setUpdatedBy(by);

        // All products and plans in one query, however many lines there are.
        List<Long> productIds = request.lines().stream().map(OrderRequest.Line::productId).distinct().toList();
        Map<Long, Product> found = products.findByProductIdIn(productIds).stream()
                .collect(Collectors.toMap(Product::getProductId, Function.identity()));
        for (OrderRequest.Line line : request.lines()) {
            order.addItem(newLine(order, line, found.get(line.productId()), account.getCurrencyCode(), by));
        }
        order.setTotalAmount(order.getItems().stream().map(OrderItem::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add));
        return OrderResponse.of(orders.saveAndFlush(order));
    }

    @Transactional(readOnly = true)
    public OrderResponse get(Long id) {
        return OrderResponse.of(orders.findById(id).orElseThrow(() -> notFound(id)));
    }

    /** Newest first; every customer when customerId is null. */
    @Transactional(readOnly = true)
    public OrderPage list(Long customerId, int page, int size) {
        PageRequest request = PageRequest.of(page, size, Sort.by("orderId").descending());
        return OrderPage.of(customerId == null ? orders.findAll(request)
                : orders.findByBusinessEntityBusinessEntityId(customerId, request));
    }

    /** Cancelling twice is safe. The lock makes a cancel and an activation of the same order wait for each other. */
    @Transactional
    public OrderResponse cancel(Long id, String by) {
        Order order = orders.findByIdForUpdate(id).orElseThrow(() -> notFound(id));
        if (order.getStatus() == OrderStatus.CREATED) {
            order.setStatus(OrderStatus.CANCELLED);
            order.setUpdatedBy(by);
            orders.flush();   // so the answer carries the new updatedOn
        } else if (order.getStatus() != OrderStatus.CANCELLED) {
            throw new ConflictException("Order " + order.getOrderNumber() + " is " + order.getStatus()
                    + ", and only a CREATED order can be cancelled");
        }
        return OrderResponse.of(order);
    }

    private static OrderItem newLine(Order order, OrderRequest.Line line, Product product, String currency, String by) {
        if (product == null || !product.isActive()) {
            throw new InvalidRequestException("Product " + line.productId() + " does not exist or is not sold any more");
        }
        ChargePlan plan = product.getChargePlans().stream()
                .filter(p -> line.chargePlanId() == null ? p.isDefault() : p.getChargePlanId().equals(line.chargePlanId()))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("Product " + product.getProductCode()
                        + (line.chargePlanId() == null ? " has no default plan" : " has no plan " + line.chargePlanId())));
        if (plan.getPlanType() == PlanType.PREPAID) {
            throw new InvalidRequestException("PREPAID plans are not supported yet");   // older products can have one
        }
        if (!plan.getCurrency().equals(currency)) {
            throw new InvalidRequestException("Plan " + plan.getChargePlanId() + " is in " + plan.getCurrency()
                    + ", but the billing account is in " + currency);
        }
        OrderItem item = new OrderItem();
        item.setOrderLineItemNumber(order.getOrderNumber() + "-" + (order.getItems().size() + 1));
        item.setProduct(product);
        item.setChargePlan(plan);
        item.setChargePlanType(plan.getPlanType());
        BigDecimal oneOff = zeroIfNull(plan.getOneOffCharge());
        item.setUnitPrice(oneOff);
        item.setPrice(zeroIfNull(plan.getRecurringCharge()).add(oneOff));
        item.setCreatedBy(by);
        item.setUpdatedBy(by);
        return item;
    }

    private static BigDecimal zeroIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static OrderNotFoundException notFound(Long id) {
        return new OrderNotFoundException("Order NOT FOUND for Id: " + id);
    }
}
