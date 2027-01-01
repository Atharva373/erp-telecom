package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.dto.PostingPeriodRequest;
import com.atharva.erp_telecom.accounting.dto.PostingPeriodResponse;
import com.atharva.erp_telecom.accounting.persistence.config.PostingPeriodEntity;
import com.atharva.erp_telecom.accounting.enums.PeriodStatus;
import com.atharva.erp_telecom.accounting.persistence.repository.PostingPeriodRepository;
import com.atharva.erp_telecom.accounting.mapper.AccountingMappers;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class PostingPeriodService {

    private final PostingPeriodRepository postingPeriodRepository;
    private final CompanyRepository companyRepository;
    private final AccountingMappers mappers;
    private final Clock ledgerClock;

    public PostingPeriodService(PostingPeriodRepository postingPeriodRepository, CompanyRepository companyRepository,
                                AccountingMappers mappers, Clock ledgerClock) {
        this.ledgerClock = ledgerClock;
        this.postingPeriodRepository = postingPeriodRepository;
        this.companyRepository = companyRepository;
        this.mappers = mappers;
    }

    /* ==============================
       CREATION
       ============================== */

    @Transactional
    public PostingPeriodResponse create(PostingPeriodRequest req) {
        CompanyEntity company = companyRepository.findByCompanyCode(req.companyCode())
                .orElseThrow(() -> new ResourceNotFoundException("Company " + req.companyCode() + " not found"));
        if (postingPeriodRepository.findByCompany_CompanyCodeAndFiscalYearAndPostingPeriod(
                req.companyCode(), req.fiscalYear(), req.postingPeriod()).isPresent()) {
            throw new ConflictException("Posting period " + req.fiscalYear() + "-" + req.postingPeriod()
                    + " of " + req.companyCode() + " already exists");
        }
        return mappers.toPostingPeriodResponse(postingPeriodRepository.save(mappers.toPostingPeriodEntity(req, company)));
    }

    /* ==============================
       PERIOD STATE TRANSITIONS
       ============================== */

    @Transactional
    public void close(Long periodId, String user) {

        PostingPeriodEntity period = get(periodId);

        if (period.getStatus() != PeriodStatus.OPEN) {
            throw new ConflictException("Only OPEN periods can be closed");
        }

        period.setStatus(PeriodStatus.CLOSED);
        period.setClosedOn(LocalDateTime.now(ledgerClock));
        period.setClosedBy(user);
    }

    @Transactional
    public void open(Long periodId) {

        PostingPeriodEntity period = get(periodId);

        if (period.getStatus() == PeriodStatus.LOCKED) {
            throw new ConflictException("LOCKED period cannot be reopened");
        }

        period.setStatus(PeriodStatus.OPEN);
        period.setClosedOn(null);
        period.setClosedBy(null);
    }

    @Transactional
    public void lock(Long periodId, String user) {

        PostingPeriodEntity period = get(periodId);

        if (period.getStatus() != PeriodStatus.CLOSED) {
            throw new ConflictException("Only CLOSED periods can be locked");
        }

        period.setStatus(PeriodStatus.LOCKED);
        period.setClosedOn(LocalDateTime.now(ledgerClock));
        period.setClosedBy(user);
    }

    /* ==============================
       QUERY HELPERS
       ============================== */

    public PostingPeriodEntity get(Long id) {
        return postingPeriodRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Posting period with id " + id + " not found")
                );
    }

    @Transactional(readOnly = true)
    public List<PostingPeriodResponse> getAll(String companyCode, Integer fiscalYear) {
        List<PostingPeriodEntity> returnedPeriods = postingPeriodRepository.findByCompany_CompanyCodeAndFiscalYear(
                companyCode, fiscalYear != null ? fiscalYear : LocalDate.now(ledgerClock).getYear()
        );
        return returnedPeriods.stream()
                .map(mappers::toPostingPeriodResponse).toList();
    }

    public PostingPeriodEntity getRequiredOpenPeriod(String companyCode,LocalDate eventDate){

        PostingPeriodEntity period = postingPeriodRepository.getRequiredPeriod(companyCode, eventDate.atStartOfDay());
        if (period == null) {
            throw new IllegalPostingRuleException("Posting period not configured for company=" + companyCode + ", date=" + eventDate);
        }

        if (period.getStatus() != PeriodStatus.OPEN) {
            throw new IllegalPostingRuleException("Posting period is closed for company=" + companyCode + ", period=" + period.getPostingPeriod());
        }
        return period;
    }
}
