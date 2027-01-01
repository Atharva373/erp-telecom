package com.atharva.erp_telecom.utils;

import com.atharva.erp_telecom.accounting.dto.*;
import com.atharva.erp_telecom.finance.dto.CompanyRequest;
import com.atharva.erp_telecom.finance.dto.CompanyResponse;
import com.atharva.erp_telecom.accounting.persistence.config.ChartOfAccountEntity;
import com.atharva.erp_telecom.accounting.persistence.config.PostingRuleEntity;
import com.atharva.erp_telecom.accounting.persistence.config.PostingRuleLineEntity;
import com.atharva.erp_telecom.finance.persistence.masterdata.CompanyEntity;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.accounting.persistence.repository.ChartOfAccountRepository;
import com.atharva.erp_telecom.finance.persistence.repository.CompanyRepository;

import java.util.List;
import java.util.stream.Collectors;

public class EntityDtoMappers {

    /**
     *  COMPANY RELATED MAPPERS
     */
    public static CompanyEntity mapCompanyRequestToCompany(CompanyRequest request, CompanyRepository companyRepository){
        CompanyEntity companyEntity = new CompanyEntity();
        companyEntity.setCompanyCode(request.getCompanyCode());
        companyEntity.setCompanyName(request.getCompanyName());
        companyEntity.setDocumentPrefix(request.getDocumentPrefix());
        companyEntity.setAddressLine1(request.getAddressLine1());
        companyEntity.setAddressLine2(request.getAddressLine2());
        companyEntity.setCity(request.getCity());
        companyEntity.setState(request.getState());
        companyEntity.setStateCode(request.getStateCode());
        companyEntity.setPinCode(request.getPinCode());
        companyEntity.setGstCode(request.getGstCode());
        companyEntity.setGstNumber(request.getGstNumber());
        companyEntity.setPanNumber(request.getPanNumber());
        companyEntity.setCinNumber(request.getCinNumber());
        companyEntity.setEmail(request.getEmail());
        companyEntity.setCurrencyCode(request.getCurrencyCode());
        companyEntity.setPhoneNumber(request.getPhoneNumber());
        CrudUtils.updateIfNotNull(companyEntity::setFiscalYearStartMonth, request.getFiscalYearStartMonth());
        companyEntity.setParent(Boolean.TRUE.equals(request.getIsParent()));

        if(request.getParentCompanyId() != null){
            CompanyEntity parent = companyRepository.findById(request.getParentCompanyId())
                    .orElseThrow(() -> new ResourceNotFoundException("Parent company with id " + request.getParentCompanyId() + " not found"));
            companyEntity.setParentCompany(parent);
        }
        return companyEntity;
    }

    public static CompanyResponse mapCompanyToCompanyResponse(CompanyEntity fetchedCompanyEntity, List<CompanyEntity> childCompanies){
        CompanyResponse response = new CompanyResponse();
        response.setCompanyId(fetchedCompanyEntity.getCompanyId());
        response.setCompanyCode(fetchedCompanyEntity.getCompanyCode());
        response.setCompanyName(fetchedCompanyEntity.getCompanyName());
        response.setDocumentPrefix(fetchedCompanyEntity.getDocumentPrefix());
        response.setAddressLine1(fetchedCompanyEntity.getAddressLine1());
        response.setAddressLine2(fetchedCompanyEntity.getAddressLine2());
        response.setCity(fetchedCompanyEntity.getCity());
        response.setState(fetchedCompanyEntity.getState());
        response.setStateCode(fetchedCompanyEntity.getStateCode());
        response.setPinCode(fetchedCompanyEntity.getPinCode());
        response.setGstCode(fetchedCompanyEntity.getGstCode());
        response.setGstNumber(fetchedCompanyEntity.getGstNumber());
        response.setPanNumber(fetchedCompanyEntity.getPanNumber());
        response.setCinNumber(fetchedCompanyEntity.getCinNumber());
        response.setEmail(fetchedCompanyEntity.getEmail());
        response.setCurrencyCode(fetchedCompanyEntity.getCurrencyCode());
        response.setPhoneNumber(fetchedCompanyEntity.getPhoneNumber());
        response.setFiscalYearStartMonth(fetchedCompanyEntity.getFiscalYearStartMonth());
        response.setIsParent(fetchedCompanyEntity.getParent());
        response.setParentCompanyId(fetchedCompanyEntity.getParentCompany() == null ? null
                : fetchedCompanyEntity.getParentCompany().getCompanyId());
        response.setChildCompanies(childCompanies.stream()
                .map(c -> new CompanyResponse.Child(c.getCompanyId(), c.getCompanyCode(), c.getCompanyName())).toList());
        response.setCreatedOn(fetchedCompanyEntity.getCreatedOn());
        response.setUpdatedOn(fetchedCompanyEntity.getUpdatedOn());
        return response;
    }


    /**
    *   POSTING RULES - MAPPERS.
    */

    public static PostingRuleEntity mapPostingRuleRequestToPostingRuleEntity(PostingRuleRequest request, ChartOfAccountRepository chartOfAccountRepository, CompanyRepository companyRepository){
        if(request == null) return null;
        PostingRuleEntity postingRuleEntity = new PostingRuleEntity();
        postingRuleEntity.setEventType(request.getEventType());
        postingRuleEntity.setDescription(request.getDescription());
        postingRuleEntity.setPostingRuleCode(request.getPostingRuleCode());
        postingRuleEntity.setCompanyEntity(companyRepository.findByCompanyCode(
                request.getCompanyCode())
                .orElseThrow(
                        () -> new ResourceNotFoundException("CompanyEntity NOT FOUND for Code :-> "+request.getCompanyCode())
                )
        );
        postingRuleEntity.setHeaderConditionExpression(request.getHeaderConditionExpression());
        postingRuleEntity.setEffectiveFrom(request.getEffectiveFrom());
        postingRuleEntity.setEffectiveTo(request.getEffectiveTo());
        postingRuleEntity.setActive(request.getActive());
        postingRuleEntity.setLines(
                request.getLines()
                .stream()
                .map(line -> mapPostingRuleLineRequestToPostingRuleLine(line,chartOfAccountRepository))
                .collect(Collectors.toList())
        );
        return postingRuleEntity;
    }

    public static PostingRuleLineEntity mapPostingRuleLineRequestToPostingRuleLine(PostingRuleLineDTO line, ChartOfAccountRepository chartOfAccountRepository){
        if(line == null) return null;
        PostingRuleLineEntity postingRuleLineEntity = new PostingRuleLineEntity();
        postingRuleLineEntity.setAccount(chartOfAccountRepository.findByAccountCode(line.getAccountCode())
                .orElseThrow(() -> new ResourceNotFoundException("CoA NOT FOUND FOR :-> "+line.getAccountCode())));
        postingRuleLineEntity.setEntryType(line.getEntryType());
        postingRuleLineEntity.setAmountExpression(line.getAmountExpression());
        postingRuleLineEntity.setSortOrder(line.getSortOrder());
        return postingRuleLineEntity;
    }

    public static PostingRuleResponse mapPostingRuleToPostingRuleResponse(PostingRuleEntity postingRuleEntity){
        if(postingRuleEntity == null) return null;
        PostingRuleResponse response = new PostingRuleResponse();
        response.setId(postingRuleEntity.getId());
        response.setEventType(postingRuleEntity.getEventType());
        response.setDescription(postingRuleEntity.getDescription());
        response.setHeaderConditionExpression(postingRuleEntity.getHeaderConditionExpression());
        // A rule without a company is for every company.
        response.setCompanyCode(postingRuleEntity.getCompanyEntity() == null ? null
                : postingRuleEntity.getCompanyEntity().getCompanyCode());
        response.setEffectiveFrom(postingRuleEntity.getEffectiveFrom());
        response.setEffectiveTo(postingRuleEntity.getEffectiveTo());
        response.setCreatedOn(postingRuleEntity.getCreatedOn());
        response.setModifiedOn(postingRuleEntity.getModifiedOn());
        response.setCreatedBy(postingRuleEntity.getCreatedBy());
        response.setActive(postingRuleEntity.isActive());
        response.setModifiedBy(postingRuleEntity.getModifiedBy());
        response.setPostingRuleCode(postingRuleEntity.getPostingRuleCode());
        response.setLines(
                postingRuleEntity.getLines()
                        .stream()
                        .map(EntityDtoMappers::mapPostingRuleLineToPostingRuleLineDTO)
                        .toList()
        );
        return response;
    }

    public static PostingRuleLineDTO mapPostingRuleLineToPostingRuleLineDTO(PostingRuleLineEntity line){
        if(line == null) return null;
        PostingRuleLineDTO responseLine = new PostingRuleLineDTO();
        responseLine.setEntryType(line.getEntryType());
        responseLine.setAmountExpression(line.getAmountExpression());
        responseLine.setAccountCode(line.getAccount().getAccountCode());
        responseLine.setSortOrder(line.getSortOrder());
        return responseLine;
    }

    /**
     *   CHART OF ACCOUNT - MAPPERS
     */
    public static ChartOfAccountEntity mapCoaRequestToCoa(ChartOfAccountRequest request, CompanyEntity companyEntity){
        ChartOfAccountEntity chartOfAccountEntity = new ChartOfAccountEntity();
        chartOfAccountEntity.setAccountCode(request.getAccountCode());
        chartOfAccountEntity.setAccountName(request.getAccountName());
        chartOfAccountEntity.setCategory(request.getCategory());
        chartOfAccountEntity.setSubtype(request.getSubtype());
        chartOfAccountEntity.setNormalBalance(request.getNormalBalance());
        chartOfAccountEntity.setActive(!Boolean.FALSE.equals(request.getActive()));
        chartOfAccountEntity.setManualPosting(Boolean.TRUE.equals(request.getManualPosting()));
        if (request.getEffectiveFrom() != null) {
            chartOfAccountEntity.setEffectiveFrom(request.getEffectiveFrom());
        }
        chartOfAccountEntity.setEffectiveTo(request.getEffectiveTo());
        chartOfAccountEntity.setCompanyEntity(companyEntity);
        return chartOfAccountEntity;
    }


    public static ChartOfAccountResponse mapCoaToCoaResponse(ChartOfAccountEntity chartOfAccountEntity){
        ChartOfAccountResponse response = new ChartOfAccountResponse();
        response.setId(chartOfAccountEntity.getId());
        response.setAccountCode(chartOfAccountEntity.getAccountCode());
        response.setAccountName(chartOfAccountEntity.getAccountName());
        response.setCategory(chartOfAccountEntity.getCategory());
        response.setSubtype(chartOfAccountEntity.getSubtype());
        response.setNormalBalance(chartOfAccountEntity.getNormalBalance());
        response.setActive(chartOfAccountEntity.isActive());
        response.setManualPosting(chartOfAccountEntity.isManualPosting());
        response.setEffectiveFrom(chartOfAccountEntity.getEffectiveFrom());
        response.setEffectiveTo(chartOfAccountEntity.getEffectiveTo());
        response.setCreatedOn(chartOfAccountEntity.getCreatedOn());
        response.setModifiedOn(chartOfAccountEntity.getModifiedOn());
        response.setCreatedBy(chartOfAccountEntity.getCreatedBy());
        response.setModifiedBy(chartOfAccountEntity.getModifiedBy());
        if(chartOfAccountEntity.getCompanyEntity()!=null)
            response.setCompanyCode(chartOfAccountEntity.getCompanyEntity().getCompanyCode());
        return response;
    }

}
