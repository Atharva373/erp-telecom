package com.atharva.erp_telecom.salesorder.dto;

import com.atharva.erp_telecom.salesorder.enums.ContractStatus;
import com.atharva.erp_telecom.salesorder.persistence.transactional.Contract;

import java.time.LocalDate;

public record SubscriptionResponse(Long subscriptionId, String subscriptionNumber, ContractStatus status,
                                   String subscriberId, String phone, Long customerId, Long billingAccountId,
                                   Long orderLineId, Long productId, Long chargePlanId, LocalDate startDate,
                                   LocalDate endDate, String endReason) {

    public static SubscriptionResponse of(Contract c) {
        return new SubscriptionResponse(c.getContractId(), c.getContractNumber(), c.getContractStatus(),
                c.getSubscriberId(), c.getMsisdn(), c.getBusinessEntity().getBusinessEntityId(),
                c.getFinanceProfile() == null ? null : c.getFinanceProfile().getFinanceProfileId(),
                c.getOrderItem().getOrderItemId(), c.getProduct().getProductId(),
                c.getChargePlan() == null ? null : c.getChargePlan().getChargePlanId(),
                c.getContractStartDate(), c.getContractEndDate(), c.getDeactivationReason());
    }
}
