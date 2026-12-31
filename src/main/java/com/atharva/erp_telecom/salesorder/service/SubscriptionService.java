package com.atharva.erp_telecom.salesorder.service;

import com.atharva.erp_telecom.billing.FeeType;
import com.atharva.erp_telecom.billing.ServiceDatesChanged;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.OrderNotFoundException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceItemRepository;
import com.atharva.erp_telecom.finance.persistence.repository.InvoiceItemRepository.ChargedFee;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.salesorder.dto.ActivationRequest;
import com.atharva.erp_telecom.salesorder.dto.TerminationRequest;
import com.atharva.erp_telecom.salesorder.enums.ContractStatus;
import com.atharva.erp_telecom.salesorder.enums.OrderStatus;
import com.atharva.erp_telecom.salesorder.persistence.repository.ContractRepository;
import com.atharva.erp_telecom.salesorder.persistence.repository.OrderRepository;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Order;
import com.atharva.erp_telecom.salesorder.persistence.transactional.OrderItem;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** A subscription is a Contract row: one connection that usage events can be charged to. */
@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final OrderRepository orders;
    private final ContractRepository contracts;
    private final OrderNumberGenerator numbers;
    private final MediatedUsageRepository usage;
    private final InvoiceItemRepository invoiceLines;
    private final Clock ledgerClock;
    private final ApplicationEventPublisher events;

    /**
     * Makes one active subscription for every line of the order, or none at all. Safe to send twice: the order row
     * is locked first, so a second call waits, finds the order activated and returns the same subscriptions.
     */
    @Transactional
    public List<Contract> activate(Long orderId, ActivationRequest request, String by) {
        Order order = orders.findByIdForUpdate(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order NOT FOUND for Id: " + orderId));
        if (order.getStatus() == OrderStatus.ACTIVATED) {
            return contracts.findByOrderItemOrderOrderIdOrderByContractId(orderId);
        }
        if (order.getStatus() != OrderStatus.CREATED) {
            throw new ConflictException("Order " + order.getOrderNumber() + " is " + order.getStatus()
                    + ", and only a CREATED order can be activated");
        }
        if (order.getFinanceProfile() == null || !Boolean.TRUE.equals(order.getFinanceProfile().getActive())) {
            throw new ConflictException("Order " + order.getOrderNumber() + " has no active billing account");
        }

        Map<Long, ActivationRequest.Line> lines = linesById(order, request);
        List<Contract> subscriptions = new ArrayList<>();
        for (OrderItem item : order.getItems()) {
            subscriptions.add(newSubscription(order, item, lines.get(item.getOrderItemId()), by));
        }
        try {
            contracts.saveAllAndFlush(subscriptions);
        } catch (DataIntegrityViolationException e) {
            // Another order took a subscriber id after the check in linesById. Everything rolls back.
            throw new ConflictException("A subscriber id in this request was just given to another subscription");
        }
        for (Contract subscription : subscriptions) {
            subscription.getOrderItem().setContract(subscription);
        }
        order.setStatus(OrderStatus.ACTIVATED);
        order.setUpdatedBy(by);
        events.publishEvent(new ServiceDatesChanged(order.getFinanceProfile().getFinanceProfileId()));
        return subscriptions;
    }

    /**
     * Ends the service. Usage up to and including the end date can still arrive, be charged and be corrected.
     * The row is locked first, and charging usage takes a shared lock on it, so no usage from after the end date
     * can be charged while this checks that there is none. The bill run takes the same shared lock, so the last
     * invoiced day cannot move either. Sending the same end date again changes nothing.
     */
    @Transactional
    public Contract terminate(Long id, TerminationRequest request, String by) {
        Contract subscription = contracts.findByIdForUpdate(id).orElseThrow(() -> notFound(id));
        LocalDate end = request.endDate();
        if (subscription.getContractStatus() == ContractStatus.TERMINATED && end.equals(subscription.getContractEndDate())) {
            return subscription;
        }
        if (subscription.getContractStatus() != ContractStatus.ACTIVE) {
            throw new ConflictException("Subscription " + subscription.getContractNumber() + " is "
                    + subscription.getContractStatus() + ", and only an ACTIVE subscription can be terminated");
        }
        LocalDate start = subscription.getContractStartDate();
        LocalDate today = LocalDate.now(ledgerClock);
        if (end.isBefore(start) || end.isAfter(today)) {
            throw new InvalidRequestException("endDate " + end + " must be from the start date " + start
                    + " to today, " + today);
        }
        long chargedAfter = usage.countCharged(id, end.plusDays(1).atStartOfDay(ledgerClock.getZone()).toInstant());
        if (chargedAfter > 0) {
            throw new ConflictException(chargedAfter + " usage records after " + end + " are already charged to "
                    + subscription.getContractNumber() + ". Choose a later end date or cancel those charges first");
        }
        LocalDate invoicedUntil = invoiceLines.findChargedFees(List.of(id)).stream()
                .filter(fee -> fee.feeType() == FeeType.MONTHLY).map(ChargedFee::lastDay).findFirst().orElse(null);
        if (invoicedUntil != null && end.isBefore(invoicedUntil)) {
            throw new ConflictException("The monthly fee of " + subscription.getContractNumber()
                    + " is already invoiced up to " + invoicedUntil + ", so that is the earliest end date");
        }
        subscription.setContractStatus(ContractStatus.TERMINATED);
        subscription.setContractEndDate(end);
        subscription.setDeactivationReason(request.reason());
        subscription.setUpdatedBy(by);
        events.publishEvent(new ServiceDatesChanged(subscription.getFinanceProfile().getFinanceProfileId()));
        return subscription;
    }

    @Transactional(readOnly = true)
    public Contract get(Long id) {
        return contracts.findById(id)
                .orElseThrow(() -> notFound(id));
    }

    private static ResourceNotFoundException notFound(Long id) {
        return new ResourceNotFoundException("Subscription " + id + " not found");
    }

    /** Newest first. A filter that is null is not used. */
    @Transactional(readOnly = true)
    public Page<Contract> search(Long customerId, Long billingAccountId, String subscriberId, int page, int size) {
        return contracts.search(customerId, billingAccountId, subscriberId,
                PageRequest.of(page, size, Sort.by("contractId").descending()));
    }

    /** Every line of the order exactly once, each with a subscriber id that was never used. */
    private Map<Long, ActivationRequest.Line> linesById(Order order, ActivationRequest request) {
        Map<Long, ActivationRequest.Line> lines = new HashMap<>();
        Set<String> subscriberIds = new HashSet<>();
        for (ActivationRequest.Line line : request.lines()) {
            if (lines.put(line.orderLineId(), line) != null) {
                throw new InvalidRequestException("Order line " + line.orderLineId() + " is in the request twice");
            }
            if (!subscriberIds.add(line.subscriberId())) {
                throw new InvalidRequestException("Subscriber id " + line.subscriberId() + " is in the request twice");
            }
        }
        List<Long> needed = order.getItems().stream().map(OrderItem::getOrderItemId).toList();
        if (!lines.keySet().equals(Set.copyOf(needed))) {
            throw new InvalidRequestException("The request must have every line of order " + order.getOrderNumber()
                    + ": " + needed);
        }
        List<String> used = contracts.findBySubscriberIdIn(subscriberIds).stream().map(Contract::getSubscriberId).toList();
        if (!used.isEmpty()) {
            throw new ConflictException("Subscriber ids already used, also if that subscription has ended: " + used);
        }
        return lines;
    }

    private Contract newSubscription(Order order, OrderItem item, ActivationRequest.Line line, String by) {
        LocalDate today = LocalDate.now(ledgerClock);
        LocalDate orderDate = order.getCreatedOn().toLocalDate();
        LocalDate start = Objects.requireNonNullElse(line.startDate(), today);
        if (start.isBefore(orderDate) || start.isAfter(today)) {
            throw new InvalidRequestException("startDate " + start + " must be from the order date " + orderDate
                    + " to today, " + today);
        }
        Contract subscription = new Contract();
        subscription.setContractNumber(numbers.nextSubscription());
        subscription.setBusinessEntity(order.getBusinessEntity());
        subscription.setFinanceProfile(order.getFinanceProfile());
        subscription.setProduct(item.getProduct());
        subscription.setChargePlan(item.getChargePlan());
        subscription.setOrderItem(item);
        subscription.setSubscriberId(line.subscriberId());
        subscription.setMsisdn(line.phone());
        subscription.setContractStartDate(start);
        subscription.setContractStatus(ContractStatus.ACTIVE);
        subscription.setCreatedBy(by);
        subscription.setUpdatedBy(by);
        return subscription;
    }
}
