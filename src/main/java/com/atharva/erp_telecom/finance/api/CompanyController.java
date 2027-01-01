package com.atharva.erp_telecom.finance.api;

import com.atharva.erp_telecom.finance.dto.CompanyRequest;
import com.atharva.erp_telecom.finance.dto.CompanyResponse;
import com.atharva.erp_telecom.finance.service.CompanyService;
import com.atharva.erp_telecom.utils.RequestBodies;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("companies")
@PreAuthorize("hasAnyRole('ADMIN','CONSULTANT')")
public class CompanyController {

    private final CompanyService companyService;
    private final ObjectMapper objectMapper;

    public CompanyController(CompanyService companyService, ObjectMapper objectMapper) {
        this.companyService = companyService;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/create")
    public ResponseEntity<?> createCompany(@RequestParam(value = "bulk",defaultValue = "false")
                                              boolean bulk, @RequestBody Object request){
        List<CompanyResponse> created = companyService.createCompanies(
                RequestBodies.read(objectMapper, request, bulk, CompanyRequest.class));
        return new ResponseEntity<>(bulk ? created : created.get(0), HttpStatus.CREATED);
    }

    @GetMapping
    public ResponseEntity<List<CompanyResponse>> getAllCompanies(){
        return new ResponseEntity<>(companyService.getAllCompanies(),HttpStatus.OK);
    }

    @GetMapping("/{id}")
    public ResponseEntity<CompanyResponse> getCompanyById(@PathVariable("id") Long id){
        return new ResponseEntity<>(companyService.getCompanyById(id),HttpStatus.OK);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<CompanyResponse> updateCompany(
            @PathVariable Long id,
            @RequestBody CompanyRequest request) {
        CompanyResponse updatedCompany = companyService.updateCompany(id, request);
        return ResponseEntity.ok(updatedCompany);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String,Object>> deleteCompany(@PathVariable(value = "id") Long id){
        Map<String, Object> response = companyService.deleteCompany(id);
        return ResponseEntity.ok(response);
    }

}
