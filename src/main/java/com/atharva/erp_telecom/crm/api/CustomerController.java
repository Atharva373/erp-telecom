package com.atharva.erp_telecom.crm.api;

import com.atharva.erp_telecom.crm.dto.CustomerRequest;
import com.atharva.erp_telecom.crm.dto.CustomerResponse;
import com.atharva.erp_telecom.crm.dto.CustomerUpdateRequest;
import com.atharva.erp_telecom.crm.persistence.masterdata.BusinessEntity;
import com.atharva.erp_telecom.crm.service.CustomerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Customers cannot be deleted: invoices and journals refer to them. */
@PreAuthorize("hasAnyRole('ADMIN','AGENT')")
@RestController
@RequestMapping("/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService service;

    public record CustomerPage(List<CustomerResponse> customers, int page, int size, long total) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CustomerResponse create(@Valid @RequestBody CustomerRequest request) {
        return CustomerResponse.of(service.create(request));
    }

    /** search looks in the name and the email. */
    @GetMapping
    public CustomerPage list(@RequestParam(defaultValue = "") String search,
                             @RequestParam(defaultValue = "0") @Min(0) int page,
                             @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Page<BusinessEntity> found = service.search(search, page, size);
        return new CustomerPage(found.map(CustomerResponse::of).getContent(), page, size, found.getTotalElements());
    }

    @GetMapping("/{id}")
    public CustomerResponse get(@PathVariable Long id) {
        return CustomerResponse.of(service.get(id));
    }

    @PatchMapping("/{id}")
    public CustomerResponse update(@PathVariable Long id, @Valid @RequestBody CustomerUpdateRequest request) {
        return CustomerResponse.of(service.update(id, request));
    }
}
