package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.dto.PostingPeriodPolicyRequest;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodPolicyEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodPolicyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Service
public class PostingPeriodPolicyService {

    private final PostingPeriodPolicyRepository repository;

    public PostingPeriodPolicyService(PostingPeriodPolicyRepository repository) {
        this.repository = repository;
    }

    /**
     * Always creates a new policy row. Fields the request leaves null keep the entity's defaults
     * (5 / 10 / 0 minutes, 7 days, no backdated or future posting).
     */
    @Transactional
    public PostingPeriodPolicyEntity create(PostingPeriodPolicyRequest request) {
        PostingPeriodPolicyEntity policy = new PostingPeriodPolicyEntity();
        policy.setCompanyCode(request.companyCode());
        if (request.bufferBeforeEndMinutes() != null) policy.setBufferBeforeEndMinutes(request.bufferBeforeEndMinutes());
        if (request.bufferAfterStartMinutes() != null) policy.setBufferAfterStartMinutes(request.bufferAfterStartMinutes());
        if (request.softCloseAfterMinutes() != null) policy.setSoftCloseAfterMinutes(request.softCloseAfterMinutes());
        if (request.hardLockAfterDays() != null) policy.setHardLockAfterDays(request.hardLockAfterDays());
        if (request.allowBackdatedPosting() != null) policy.setAllowBackdatedPosting(request.allowBackdatedPosting());
        if (request.allowFuturePosting() != null) policy.setAllowFuturePosting(request.allowFuturePosting());
        policy.setEffectiveFrom(request.effectiveFrom());
        policy.setEffectiveTo(request.effectiveTo());
        return repository.save(policy);
    }

    public PostingPeriodPolicyEntity getEffectivePolicy(
            String companyCode,
            LocalDate onDate
    ) {
        return repository.findEffectivePolicy(companyCode, onDate)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "No active Posting Period Policy found for company " + companyCode
                        )
                );
    }
}
