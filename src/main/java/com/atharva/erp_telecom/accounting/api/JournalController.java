package com.atharva.erp_telecom.accounting.api;

import com.atharva.erp_telecom.accounting.dto.JournalResponse;
import com.atharva.erp_telecom.accounting.dto.JournalReversalRequest;
import com.atharva.erp_telecom.accounting.dto.ManualJournalRequest;
import com.atharva.erp_telecom.accounting.service.ManualJournalService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** Journals can be entered, looked at and reversed. There is no change and no delete. */
@RestController
@RequestMapping("/journals")
@RequiredArgsConstructor
public class JournalController {

    private final ManualJournalService service;

    /** 201 for a new journal, 200 when the same voucher had been entered before. */
    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping
    public ResponseEntity<JournalResponse> enter(@Valid @RequestBody ManualJournalRequest request, Principal user) {
        ManualJournalService.Entered entered = service.enter(request, user.getName());
        return ResponseEntity.status(entered.created() ? HttpStatus.CREATED : HttpStatus.OK).body(entered.journal());
    }

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE')")
    @PostMapping("/{id}/reverse")
    public JournalResponse reverse(@PathVariable Long id, @Valid @RequestBody JournalReversalRequest request, Principal user) {
        return service.reverse(id, request.reason(), user.getName());
    }

    @PreAuthorize("hasAnyRole('ADMIN','FINANCE','AUDITOR')")
    @GetMapping("/{id}")
    public JournalResponse get(@PathVariable Long id) {
        return service.get(id);
    }
}
