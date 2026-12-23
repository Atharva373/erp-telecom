package com.atharva.erp_telecom.crm.dto;

import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;

import java.time.LocalDateTime;

/** name is the legal name of a business, or the first and last name of a person. */
public record CustomerResponse(Long id, BusinessEntityType type, String name, String firstName, String lastName,
                               String legalName, String email, String phone, String addressLine1,
                               String addressLine2, String stateCode, LocalDateTime createdOn,
                               LocalDateTime modifiedOn) {

    public static CustomerResponse of(BusinessEntity c) {
        String name = c.getEntityType() == BusinessEntityType.ENTERPRISE
                ? c.getLegalName() : c.getFirstName() + " " + c.getLastName();
        return new CustomerResponse(c.getBusinessEntityId(), c.getEntityType(), name, c.getFirstName(),
                c.getLastName(), c.getLegalName(), c.getEmail(),
                c.getContactNumber() == null ? null : c.getContactNumber().toString(),
                c.getAddressLine1(), c.getAddressLine2(), c.getRegion(), c.getCreatedOn(), c.getModifiedOn());
    }
}
