package com.atharva.erp_telecom.accounting.api;

import com.atharva.erp_telecom.accounting.dto.PostingPeriodRequest;
import com.atharva.erp_telecom.accounting.dto.PostingPeriodResponse;
import com.atharva.erp_telecom.accounting.service.PostingPeriodService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/config/finance/accounting/posting-periods")
@PreAuthorize("hasAnyRole('ADMIN','CONSULTANT')")
public class PostingPeriodController {

    private final PostingPeriodService service;

    public PostingPeriodController(PostingPeriodService service) {
        this.service = service;
    }

    /* ==============================
       CREATE
       ============================== */

    @PostMapping
    public ResponseEntity<PostingPeriodResponse> create(
            @Valid @RequestBody PostingPeriodRequest request) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(service.create(request));
    }

    /* ==============================
       STATE TRANSITIONS
       ============================== */

    @PostMapping("/{id}/close")
    public ResponseEntity<?> close(@PathVariable Long id, Principal user) {
        service.close(id, user.getName());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{id}/open")
    public ResponseEntity<?> open(@PathVariable Long id) {
        service.open(id);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{id}/lock")
    public ResponseEntity<?> lock(@PathVariable Long id, Principal user) {
        service.lock(id, user.getName());
        return ResponseEntity.ok().build();
    }

    /* ==============================
       READ
       ============================== */

    /** The periods of one year, by default the current one. */
    @GetMapping
    public ResponseEntity<List<PostingPeriodResponse>> getAll(
            @RequestParam(name = "companyCode") String companyCode,
            @RequestParam(name = "fiscalYear", required = false) Integer fiscalYear) {
        return ResponseEntity.ok(service.getAll(companyCode, fiscalYear));
    }
}
