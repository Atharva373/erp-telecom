package com.atharva.erp_telecom.reconciliation;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Demo helper so Postman can start a reconciliation and read it back (KDD-44). Like /dev/billing it
 * only exists when photon.dev.endpoints.enabled=true. ReconciliationJob calls the same service.
 */
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/reconciliation")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevReconciliationController {

    private final ReconciliationService service;
    private final ReconciliationRunRepository runs;
    private final ReconciliationFindingRepository findings;

    /** Checks everything up to the end of asOf, e.g. POST /dev/reconciliation/runs?asOf=2026-12-31 */
    @PostMapping("/runs")
    public Map<String, Object> run(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return view(service.run(asOf));
    }

    @GetMapping("/runs/{id}")
    public ResponseEntity<Map<String, Object>> get(@PathVariable Long id) {
        return runs.findById(id)
                .map(run -> ResponseEntity.ok(view(run)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message", "No reconciliation run " + id)));
    }

    private Map<String, Object> view(ReconciliationRunEntity run) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", run.getId());
        out.put("asOf", run.getAsOf());
        out.put("status", run.getStatus());
        out.put("startedAt", run.getStartedAt());
        out.put("finishedAt", run.getFinishedAt());
        out.put("usageCount", run.getUsageCount());
        out.put("zeroRatedCount", run.getZeroRatedCount());
        out.put("invoiceCount", run.getInvoiceCount());
        out.put("errorCount", run.getErrorCount());
        out.put("errorAmount", run.getErrorAmount());
        out.put("warningCount", run.getWarningCount());
        if (run.getFailureReason() != null) {
            out.put("failureReason", run.getFailureReason());
        }
        out.put("findings", findings.findByRun_IdOrderById(run.getId()).stream().map(f -> {
            Map<String, Object> finding = new LinkedHashMap<>();
            finding.put("check", f.getCheckCode());
            finding.put("severity", f.getSeverity());
            finding.put("record", f.getRecordRef());
            finding.put("billingAccountId", f.getBillingAccountId());
            finding.put("expected", f.getExpectedAmount());
            finding.put("actual", f.getActualAmount());
            finding.put("difference", f.difference());
            finding.put("message", f.getMessage());
            return finding;
        }).toList());
        return out;
    }
}
