package com.atharva.erp_telecom.accounting.service;

import com.atharva.erp_telecom.accounting.dto.ChartOfAccountRequest;
import com.atharva.erp_telecom.accounting.dto.ChartOfAccountResponse;
import com.atharva.erp_telecom.accounting.enums.AccountCategory;
import com.atharva.erp_telecom.accounting.enums.NormalBalance;
import com.atharva.erp_telecom.accounting.persistence.config.ChartOfAccountEntity;
import com.atharva.erp_telecom.accounting.persistence.repository.ChartOfAccountRepository;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.utils.CrudUtils;
import com.atharva.erp_telecom.utils.EntityDtoMappers;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The chart of accounts. Once an account has journals, its number and type are fixed and it cannot be deleted:
 * otherwise reports for earlier days would change.
 */
@Service
@RequiredArgsConstructor
public class ChartOfAccountService {

    private final ChartOfAccountRepository repository;
    private final CompanyRepository companyRepository;

    /** Without a company code the account is for all companies. */
    @Transactional
    public ChartOfAccountResponse create(ChartOfAccountRequest request) {
        if (isBlank(request.getAccountCode()) || isBlank(request.getAccountName()) || request.getCategory() == null) {
            throw new InvalidRequestException("accountCode, accountName and category are required");
        }
        requireFree(request.getAccountCode());
        CompanyEntity company = isBlank(request.getCompanyCode()) ? null
                : companyRepository.findByCompanyCode(request.getCompanyCode())
                .orElseThrow(() -> new ResourceNotFoundException("Company " + request.getCompanyCode() + " not found"));
        if (request.getNormalBalance() == null) {
            request.setNormalBalance(normalBalance(request.getCategory()));
        }
        return EntityDtoMappers.mapCoaToCoaResponse(repository.save(EntityDtoMappers.mapCoaRequestToCoa(request, company)));
    }

    @Transactional(readOnly = true)
    public List<ChartOfAccountResponse> getAll() {
        return repository.findAll().stream().map(EntityDtoMappers::mapCoaToCoaResponse).toList();
    }

    @Transactional(readOnly = true)
    public ChartOfAccountResponse getById(Long id) {
        return EntityDtoMappers.mapCoaToCoaResponse(find(id));
    }

    /** Changes only the fields that are sent. */
    @Transactional
    public ChartOfAccountResponse update(Long id, ChartOfAccountRequest request) {
        ChartOfAccountEntity account = find(id);
        boolean otherCode = request.getAccountCode() != null && !request.getAccountCode().equals(account.getAccountCode());
        boolean otherType = request.getCategory() != null && request.getCategory() != account.getCategory()
                || request.getNormalBalance() != null && request.getNormalBalance() != account.getNormalBalance();
        if (otherCode || otherType) {
            if (repository.hasJournals(account.getAccountCode())) {
                throw new ConflictException("Account " + account.getAccountCode()
                        + " has journals, so its number and type cannot change any more");
            }
            if (otherCode) {
                requireFree(request.getAccountCode());
            }
        }
        CrudUtils.updateIfNotNull(account::setAccountCode, request.getAccountCode());
        CrudUtils.updateIfNotNull(account::setAccountName, request.getAccountName());
        CrudUtils.updateIfNotNull(account::setActive, request.getActive());
        CrudUtils.updateIfNotNull(account::setCategory, request.getCategory());
        CrudUtils.updateIfNotNull(account::setSubtype, request.getSubtype());
        CrudUtils.updateIfNotNull(account::setNormalBalance, request.getNormalBalance());
        CrudUtils.updateIfNotNull(account::setManualPosting, request.getManualPosting());
        CrudUtils.updateIfNotNull(account::setEffectiveFrom, request.getEffectiveFrom());
        CrudUtils.updateIfNotNull(account::setEffectiveTo, request.getEffectiveTo());
        return EntityDtoMappers.mapCoaToCoaResponse(repository.save(account));
    }

    @Transactional
    public void delete(Long id) {
        ChartOfAccountEntity account = find(id);
        if (repository.hasJournals(account.getAccountCode())) {
            throw new ConflictException("Account " + account.getAccountCode()
                    + " has journals and cannot be deleted. Set it to inactive instead");
        }
        if (repository.isUsedByPostingRule(id)) {
            throw new ConflictException("Account " + account.getAccountCode() + " is used by a posting rule and cannot be deleted");
        }
        repository.delete(account);
    }

    private ChartOfAccountEntity find(Long id) {
        return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Account with id " + id + " not found"));
    }

    private void requireFree(String accountCode) {
        if (repository.findByAccountCode(accountCode).isPresent()) {
            throw new ConflictException("Account " + accountCode + " already exists");
        }
    }

    private static NormalBalance normalBalance(AccountCategory category) {
        return category == AccountCategory.ASSET || category == AccountCategory.EXPENSE
                ? NormalBalance.DEBIT : NormalBalance.CREDIT;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
