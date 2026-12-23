package com.atharva.erp_telecom.crm.service;

import com.atharva.erp_telecom.crm.dto.CustomerRequest;
import com.atharva.erp_telecom.crm.dto.CustomerUpdateRequest;
import com.atharva.erp_telecom.crm.enums.BusinessEntityType;
import com.atharva.erp_telecom.crm.enums.IndianState;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.crm.persistence.repository.BusinessEntityRepository;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.utils.CrudUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A customer is a BusinessEntity row: the person or business we sell to. Who pays is the billing account. */
@Service
@RequiredArgsConstructor
public class CustomerService {

    private final BusinessEntityRepository customers;

    @Transactional
    public BusinessEntity create(CustomerRequest request) {
        BusinessEntity customer = new BusinessEntity();
        customer.setEntityType(request.type());
        apply(customer, new CustomerUpdateRequest(request.firstName(), request.lastName(), request.legalName(),
                request.email(), request.phone(), request.addressLine1(), request.addressLine2(),
                request.stateCode()));
        return customers.save(customer);
    }

    @Transactional
    public BusinessEntity update(Long id, CustomerUpdateRequest request) {
        BusinessEntity customer = get(id);
        apply(customer, request);
        return customers.saveAndFlush(customer);   // flushed so the answer carries the new modifiedOn
    }

    public BusinessEntity get(Long id) {
        return customers.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer " + id + " not found"));
    }

    /** Newest first. Empty text finds everyone. */
    public Page<BusinessEntity> search(String text, int page, int size) {
        return customers.search(text.strip(), PageRequest.of(page, size, Sort.by("businessEntityId").descending()));
    }

    private static void apply(BusinessEntity customer, CustomerUpdateRequest request) {
        CrudUtils.updateIfNotNull(customer::setFirstName, strip(request.firstName()));
        CrudUtils.updateIfNotNull(customer::setLastName, strip(request.lastName()));
        CrudUtils.updateIfNotNull(customer::setLegalName, strip(request.legalName()));
        CrudUtils.updateIfNotNull(customer::setEmail, request.email());
        CrudUtils.updateIfNotNull(customer::setContactNumber,
                request.phone() == null ? null : Long.valueOf(request.phone()));
        CrudUtils.updateIfNotNull(customer::setAddressLine1, strip(request.addressLine1()));
        CrudUtils.updateIfNotNull(customer::setAddressLine2, strip(request.addressLine2()));
        if (request.stateCode() != null && IndianState.fromCode(request.stateCode()) == null) {
            throw new InvalidRequestException("stateCode " + request.stateCode()
                    + " is not a GST state code such as 27 for Maharashtra");
        }
        CrudUtils.updateIfNotNull(customer::setRegion, request.stateCode());

        // Checked on the result, so an update cannot blank out a name that the type needs.
        if (customer.getEntityType() == BusinessEntityType.ENTERPRISE) {
            require(customer.getLegalName(), "An ENTERPRISE customer needs a legalName");
        } else {
            require(customer.getFirstName(), "An INDIVIDUAL customer needs a firstName and a lastName");
            require(customer.getLastName(), "An INDIVIDUAL customer needs a firstName and a lastName");
        }
    }

    private static String strip(String value) {
        return value == null ? null : value.strip();
    }

    private static void require(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new InvalidRequestException(message);
        }
    }
}
