package com.atharva.erp_telecom.finance.service;

import com.atharva.erp_telecom.exception.custom_exceptions.ConflictException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.finance.dto.CurrencyRequest;
import com.atharva.erp_telecom.finance.persistence.masterdata.CurrencyEntity;
import com.atharva.erp_telecom.finance.persistence.repository.CurrencyRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CurrencyService {

    private final CurrencyRepository currencyRepository;

    @Autowired
    public CurrencyService(CurrencyRepository currencyRepository) {
        this.currencyRepository = currencyRepository;
    }


    /** All or none. The fields are checked by CurrencyRequest; the client never supplies an entity directly. */
    @Transactional
    public List<CurrencyEntity> create(List<CurrencyRequest> requests) {
        return requests.stream().map(r -> {
            if (currencyRepository.existsById(r.currencyCode())) {
                throw new ConflictException("Currency " + r.currencyCode() + " already exists");
            }
            CurrencyEntity entity = new CurrencyEntity();
            entity.setCurrencyCode(r.currencyCode());
            entity.setCurrencyName(r.currencyName());
            entity.setDecimalPlaces(r.decimalPlaces());
            entity.setSymbol(r.symbol());
            return currencyRepository.save(entity);
        }).toList();
    }

    public CurrencyEntity getActive(String currencyCode) {
        return currencyRepository
                .findByCurrencyCodeAndActiveTrue(currencyCode)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Inactive or unknown currency: " + currencyCode)
                );
    }

    public List<CurrencyEntity> getAllActive() {
        return currencyRepository.findAll()
                .stream()
                .filter(CurrencyEntity::isActive)
                .toList();
    }
}
