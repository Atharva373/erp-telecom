package com.atharva.erp_telecom.usage;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.LocalDate;

/** Brings uninvoiced charges to the prices in the table. GET shows what would change, POST does it. Never on a schedule (KDD-56). */
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/usage/re-rates")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevUsageReRateController {

    private final UsageReRateService service;

    /** expectedCharges is "charges" from the preview, so nobody can run this without having looked. */
    public record RunRequest(@NotNull Long chargePlanId, @NotNull UsageType usageType, @NotNull LocalDate from,
                             @NotNull @Positive Integer expectedCharges, @NotBlank @Size(max = 500) String reason) {
    }

    @GetMapping
    public ReRatePreview preview(@RequestParam Long chargePlanId, @RequestParam UsageType usageType,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from) {
        return service.preview(chargePlanId, usageType, from);
    }

    @PostMapping
    public ReRateResult run(@Valid @RequestBody RunRequest request, Principal user) {
        return service.run(request.chargePlanId(), request.usageType(), request.from(), request.expectedCharges(),
                request.reason(), user.getName());
    }
}
