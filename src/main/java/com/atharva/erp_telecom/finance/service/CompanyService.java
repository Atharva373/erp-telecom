package com.atharva.erp_telecom.finance.service;


import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.dto.CompanyRequest;
import com.atharva.erp_telecom.finance.dto.CompanyResponse;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;
import com.atharva.erp_telecom.utils.CrudUtils;
import com.atharva.erp_telecom.utils.EntityDtoMappers;
import com.atharva.erp_telecom.utils.Gstin;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class CompanyService {

    private final CompanyRepository companyRepository;

    public CompanyService(CompanyRepository companyRepository) {
        this.companyRepository = companyRepository;
    }

    /** All or none: one wrong company and nothing is saved. */
    @Transactional
    public List<CompanyResponse> createCompanies(List<CompanyRequest> requests) {
        List<CompanyEntity> saved = requests.stream().map(this::create).toList();
        return saved.stream().map(this::response).toList();
    }

    private CompanyEntity create(CompanyRequest request) {
        if (isBlank(request.getCompanyCode()) || isBlank(request.getCompanyName()) || isBlank(request.getCurrencyCode())) {
            throw new InvalidRequestException("companyCode, companyName and currencyCode are required");
        }
        checkFiscalYear(request);
        checkPrefix(request.getDocumentPrefix());
        checkGst(request.getGstNumber(), request.getStateCode());
        if (companyRepository.existsByCompanyCode(request.getCompanyCode())) {
            throw new ConflictException("Company " + request.getCompanyCode() + " already exists");
        }
        return companyRepository.save(EntityDtoMappers.mapCompanyRequestToCompany(request, companyRepository));
    }

    private CompanyResponse response(CompanyEntity company) {
        return EntityDtoMappers.mapCompanyToCompanyResponse(company, companyRepository.findByParentCompany(company));
    }

    private CompanyEntity find(Long id) {
        return companyRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Company with id " + id + " not found"));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Two or three capital letters. A credit note puts a C behind them, so a third letter C would make the invoices of MHC
     * look like the credit notes of MH.
     */
    private void checkPrefix(String prefix) {
        if (prefix == null) {
            return;
        }
        if (!prefix.matches("[A-Z]{2}[ABD-Z]?")) {
            throw new InvalidRequestException("documentPrefix must be two or three capital letters, and the third not a C");
        }
        if (companyRepository.existsByDocumentPrefix(prefix)) {
            throw new ConflictException("Another company already uses the documentPrefix " + prefix);
        }
    }

    /** A company is registered in the state it bills from. */
    private static void checkGst(String gstin, String stateCode) {
        if (!isBlank(gstin) && !(Gstin.isValid(gstin) && Gstin.stateCode(gstin).equals(stateCode))) {
            throw new InvalidRequestException("gstNumber " + gstin + " is not a valid GSTIN of state " + stateCode);
        }
    }

    private static void checkFiscalYear(CompanyRequest request) {
        Integer month = request.getFiscalYearStartMonth();
        if (month != null && (month < 1 || month > 12)) {
            throw new InvalidRequestException("fiscalYearStartMonth must be a month from 1 to 12");
        }
    }

    @Transactional(readOnly = true)
    public CompanyResponse getCompanyById(Long id){
        return response(find(id));
    }

    @Transactional(readOnly = true)
    public List<CompanyResponse> getAllCompanies(){
        return companyRepository.findAll().stream().map(this::response).toList();
    }

    @Transactional
    public CompanyResponse updateCompany(Long id,CompanyRequest newCompany){
        CompanyEntity existingCompanyEntity = find(id);

        CrudUtils.updateIfNotNull(existingCompanyEntity::setCompanyName,newCompany.getCompanyName());
        String prefix = newCompany.getDocumentPrefix();
        if (prefix != null && !prefix.equals(existingCompanyEntity.getDocumentPrefix())) {
            // Another company could take the old one and then give out the same invoice numbers again.
            if (existingCompanyEntity.getDocumentPrefix() != null) {
                throw new ConflictException("The documentPrefix of a company cannot change");
            }
            checkPrefix(prefix);
            existingCompanyEntity.setDocumentPrefix(prefix);
        }
        CrudUtils.updateIfNotNull(existingCompanyEntity::setAddressLine1,newCompany.getAddressLine1());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setAddressLine2,newCompany.getAddressLine2());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setCity,newCompany.getCity());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setState,newCompany.getState());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setStateCode,newCompany.getStateCode());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setPinCode,newCompany.getPinCode());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setGstCode,newCompany.getGstCode());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setGstNumber,newCompany.getGstNumber());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setPanNumber,newCompany.getPanNumber());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setCinNumber,newCompany.getCinNumber());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setEmail,newCompany.getEmail());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setPhoneNumber,newCompany.getPhoneNumber());
        checkGst(existingCompanyEntity.getGstNumber(), existingCompanyEntity.getStateCode());
        checkFiscalYear(newCompany);
        CrudUtils.updateIfNotNull(existingCompanyEntity::setFiscalYearStartMonth,newCompany.getFiscalYearStartMonth());
        CrudUtils.updateIfNotNull(existingCompanyEntity::setParent,newCompany.getIsParent());

        if (newCompany.getParentCompanyId() != null) {
            CompanyEntity parent = find(newCompany.getParentCompanyId());
            for (CompanyEntity above = parent; above != null; above = above.getParentCompany()) {
                if (above.getCompanyId().equals(id)) {
                    throw new InvalidRequestException("A company cannot be its own parent, directly or through others");
                }
            }
            existingCompanyEntity.setParentCompany(parent);
        }

        existingCompanyEntity.setUpdatedOn(LocalDateTime.now());
        existingCompanyEntity.setUpdatedBy(SecurityContextHolder.getContext().getAuthentication().getName());
        return response(companyRepository.save(existingCompanyEntity));
    }

    public Map<String,Object> deleteCompany(Long id){
        companyRepository.delete(find(id));

        Map<String,Object> response = new HashMap<>();
        response.put("message","CompanyEntity deletion successful.");
        response.put("deletedCompanyId",id);
        response.put("timeStamp",LocalDateTime.now());
        response.put("status", HttpStatus.OK.value());

        return response;
    }

}
