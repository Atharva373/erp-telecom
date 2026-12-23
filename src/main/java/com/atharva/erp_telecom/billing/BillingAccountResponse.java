package com.atharva.erp_telecom.billing;

import com.atharva.erp_telecom.finance.persistence.masterdata.FinanceProfile;

import java.time.LocalDateTime;

public record BillingAccountResponse(Long id, String accountNumber, Long customerId, String companyCode,
                                     String currencyCode, Integer billCycleDay, Integer paymentTermDays,
                                     String stateCode, String gstin, Boolean active, LocalDateTime createdOn,
                                     LocalDateTime modifiedOn) {

    static BillingAccountResponse of(FinanceProfile a) {
        return new BillingAccountResponse(a.getFinanceProfileId(), a.getProfileCode(),
                a.getBusinessEntity().getBusinessEntityId(), a.getCompanyCode(), a.getCurrencyCode(),
                a.getBillCycleDay(), a.getPaymentTermDays(), a.getPlaceOfSupplyStateCode(), a.getGstin(),
                a.getActive(), a.getCreatedOn(), a.getModifiedOn());
    }
}
