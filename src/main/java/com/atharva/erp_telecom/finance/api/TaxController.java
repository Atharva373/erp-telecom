package com.atharva.erp_telecom.finance.api;


import com.atharva.erp_telecom.finance.dto.TaxRequest;
import com.atharva.erp_telecom.finance.dto.TaxResponse;
import com.atharva.erp_telecom.finance.service.TaxService;
import com.atharva.erp_telecom.utils.RequestBodies;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("taxes")
public class TaxController {

    private final TaxService taxService;
    private final ObjectMapper objectMapper;

    public TaxController(TaxService taxService,ObjectMapper objectMapper) {
        this.taxService = taxService;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','CONSULTANT','MANAGER')")
    public ResponseEntity<Object> createTax(
            @RequestBody Object request,
            @RequestParam(value = "bulk",required = false,defaultValue ="false") boolean bulk
    ){
        Map<String,Object> response = new HashMap<>();
        List<TaxResponse> created = taxService.createTaxes(RequestBodies.read(objectMapper, request, bulk, TaxRequest.class));
        response.put("message", bulk ? "Bulk taxes created successfully." : "Single tax created successfully.");
        response.put("data", bulk ? created : created.get(0));
        response.put("timestamp", LocalDateTime.now());
        response.put("status", HttpStatus.CREATED.value());
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','CONSULTANT','MANAGER','AGENT')")
    public List<TaxResponse> getAllTaxes() {
        return taxService.getAllTaxes();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','CONSULTANT','MANAGER','AGENT')")
    public TaxResponse getTaxById(@PathVariable Long id) {
        return taxService.getTaxById(id);
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','CONSULTANT','MANAGER')")
    public ResponseEntity<Object> updateTax(
            @PathVariable Long id,
            @RequestBody TaxRequest request
    ) {
        TaxResponse updatedTax = taxService.updateTax(id, request);

        Map<String, Object> response = new HashMap<>();
        response.put("message", "TaxEntity updated successfully.");
        response.put("data", updatedTax);
        response.put("timestamp", LocalDateTime.now());
        response.put("status", HttpStatus.OK.value());

        return new ResponseEntity<>(response, HttpStatus.OK);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','CONSULTANT')")
    public ResponseEntity<Map<String, Object>> deleteTax(@PathVariable Long id) {
        Map<String, Object> response = taxService.deleteTax(id);
        return new ResponseEntity<>(response, HttpStatus.OK);
    }

}
