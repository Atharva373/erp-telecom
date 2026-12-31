package com.atharva.erp_telecom.accounting.api;

import com.atharva.erp_telecom.accounting.dto.PostingPeriodPolicyRequest;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodPolicyEntity;
import com.atharva.erp_telecom.accounting.service.PostingPeriodPolicyService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/masterdata/finance/accounting/posting-period-policy")
@PreAuthorize("hasAnyRole('ADMIN','CONSULTANT')")
public class PostingPeriodPolicyController {

    private final PostingPeriodPolicyService service;

    public PostingPeriodPolicyController(PostingPeriodPolicyService service) {
        this.service = service;
    }

    // Takes a request DTO, not the entity: a body with an existing id used to overwrite that policy.
    @PostMapping
    public PostingPeriodPolicyEntity create(@Valid @RequestBody PostingPeriodPolicyRequest request) {
        return service.create(request);
    }

    @GetMapping("/active")
    public PostingPeriodPolicyEntity getActive(
            @RequestParam String companyCode,
            @RequestParam LocalDate date
    ) {
        return service.getEffectivePolicy(companyCode, date);
    }
}
