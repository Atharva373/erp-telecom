package com.atharva.erp_telecom.finance.service;


import com.atharva.erp_telecom.finance.dto.TaxRequest;
import com.atharva.erp_telecom.finance.dto.TaxResponse;
import com.atharva.erp_telecom.finance.persistence.masterdata.TaxEntity;
import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.InvalidRequestException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.persistence.repository.TaxRepository;
import com.atharva.erp_telecom.utils.CrudUtils;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class TaxService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final TaxRepository taxRepository;

    public TaxService(TaxRepository taxRepository) {
        this.taxRepository = taxRepository;
    }

    /** All or none: one wrong tax and nothing is saved. */
    @Transactional
    public List<TaxResponse> createTaxes(List<TaxRequest> requests){
        return requests.stream().map(request -> {
            TaxEntity tax = mapTaxRequestToEntity(request);
            check(tax);
            if (taxRepository.findByTaxCode(tax.getTaxCode()).isPresent()) {
                throw new ConflictException("Tax " + tax.getTaxCode() + " already exists");
            }
            return mapTaxEntityToResponse(taxRepository.save(tax));
        }).toList();
    }

    /**
     * GST inside a state is split equally into CGST and SGST; between states the same total is IGST. A row that breaks
     * this would only fail in the next bill run, or tax customers in other states differently.
     */
    private static void check(TaxEntity tax) {
        if (tax.getTaxCode() == null || tax.getTaxCode().isBlank() || tax.getTaxName() == null || tax.getTaxName().isBlank()
                || tax.getCgstPercentage() == null || tax.getSgstPercentage() == null || tax.getIgstPercentage() == null) {
            throw new InvalidRequestException(
                    "taxCode, taxName, cgstPercentage, sgstPercentage and igstPercentage are required");
        }
        if (tax.getCgstPercentage().signum() < 0 || tax.getIgstPercentage().compareTo(HUNDRED) > 0
                || tax.getCgstPercentage().compareTo(tax.getSgstPercentage()) != 0
                || tax.getIgstPercentage().compareTo(tax.getTotalTaxPercentage()) != 0) {
            throw new InvalidRequestException("cgstPercentage and sgstPercentage must be equal, and together igstPercentage");
        }
    }

    public List<TaxResponse> getAllTaxes(){
        return taxRepository.findAll()
        .stream().map(this::mapTaxEntityToResponse)
        .toList();
    }

    public TaxResponse getTaxById(Long id){
        return mapTaxEntityToResponse(taxRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("TaxEntity not found for ID: "+id)));
    }

    @Transactional
    public TaxResponse updateTax(Long id,TaxRequest request){
        TaxEntity existingTaxEntity = taxRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("TaxEntity NOT FOUND for id: "+id));

        CrudUtils.updateIfNotNull(existingTaxEntity::setTaxCode, request.getTaxCode());
        CrudUtils.updateIfNotNull(existingTaxEntity::setTaxName, request.getTaxName());
        CrudUtils.updateIfNotNull(existingTaxEntity::setCgstPercentage, request.getCgstPercentage());
        CrudUtils.updateIfNotNull(existingTaxEntity::setSgstPercentage, request.getSgstPercentage());
        CrudUtils.updateIfNotNull(existingTaxEntity::setIgstPercentage, request.getIgstPercentage());
        CrudUtils.updateIfNotNull(existingTaxEntity::setActive, request.getActive());
        CrudUtils.updateIfNotNull(existingTaxEntity::setDescription, request.getDescription());
        CrudUtils.updateIfNotNull(existingTaxEntity::setEffectiveFrom, request.getEffectiveFrom());
        CrudUtils.updateIfNotNull(existingTaxEntity::setEffectiveTo, request.getEffectiveTo());
        check(existingTaxEntity);
        existingTaxEntity.setUpdatedOn(LocalDateTime.now());

        TaxEntity updated = taxRepository.save(existingTaxEntity);
        return this.mapTaxEntityToResponse(updated);
    }
    @Transactional
    public Map<String,Object> deleteTax(Long id){
        TaxEntity existing = taxRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("TaxEntity not found for ID: " + id));
        taxRepository.delete(existing);
        Map<String,Object> response = new HashMap<>();
        response.put("message","TaxEntity deletion successful.");
        response.put("deletedTaxId",id);
        response.put("timeStamp",LocalDateTime.now());
        response.put("status", HttpStatus.OK.value());

        return response;
    }
    // Helper method to map incoming TaxRequest DTO to the TaxEntity Entity.
    private TaxEntity mapTaxRequestToEntity(TaxRequest request){
        TaxEntity taxEntity = new TaxEntity();
        taxEntity.setTaxCode(request.getTaxCode());
        taxEntity.setTaxName(request.getTaxName());
        taxEntity.setCgstPercentage(request.getCgstPercentage());
        taxEntity.setSgstPercentage(request.getSgstPercentage());
        taxEntity.setIgstPercentage(request.getIgstPercentage());
        taxEntity.setActive(request.getActive() != null ? request.getActive() : true);
        taxEntity.setDescription(request.getDescription());
        taxEntity.setEffectiveFrom(request.getEffectiveFrom());
        taxEntity.setEffectiveTo(request.getEffectiveTo());

        return taxEntity;
    }

    // Helper method to map incoming TaxEntity Entity to the TaxResponse DTO.
    private TaxResponse mapTaxEntityToResponse(TaxEntity taxEntity){
        TaxResponse response = new TaxResponse();
        response.setTaxId(taxEntity.getTaxId());
        response.setTaxCode(taxEntity.getTaxCode());
        response.setTaxName(taxEntity.getTaxName());
        response.setCgstPercentage(taxEntity.getCgstPercentage());
        response.setSgstPercentage(taxEntity.getSgstPercentage());
        response.setIgstPercentage(taxEntity.getIgstPercentage());
        response.setTotalTaxPercentage(taxEntity.getTotalTaxPercentage());
        response.setActive(taxEntity.getActive());
        response.setDescription(taxEntity.getDescription());
        response.setEffectiveFrom(taxEntity.getEffectiveFrom());
        response.setEffectiveTo(taxEntity.getEffectiveTo());
        response.setCreatedOn(taxEntity.getCreatedOn());
        response.setUpdatedOn(taxEntity.getUpdatedOn());
        return response;
    }
}
