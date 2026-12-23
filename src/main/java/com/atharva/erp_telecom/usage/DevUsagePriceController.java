package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.AffectedCharges;
import com.atharva.erp_telecom.mediation.UsagePriceService;
import com.atharva.erp_telecom.rating.UsageRateEntity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Lists a charge plan's usage prices and adds new ones. There is no update or delete, on purpose (KDD-74). */
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/usage/prices")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevUsagePriceController {

    private final UsagePriceService service;

    /** More than 6 decimals is refused, because the database would round the price without telling anyone. */
    public record AddRequest(@NotNull Long chargePlanId, @NotNull UsageType usageType,
                             @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 6) BigDecimal ratePerUnit,
                             @NotNull LocalDate effectiveFrom,
                             @NotBlank @Size(max = 500) String reason) {
    }

    /** lastDay is empty while no later price starts. A replaced entry is not used on any day. */
    public record Price(Long id, UsageType usageType, BigDecimal ratePerUnit, UsageUnit perUnit, LocalDate effectiveFrom,
                        LocalDate lastDay, boolean replaced, String reason, String createdBy, Instant createdOn) {
        static Price of(UsagePriceService.PriceEntry entry) {
            UsageRateEntity p = entry.price();
            return new Price(p.getId(), p.getUsageType(), p.getRatePerUnit(), p.getUsageType().canonicalUnit(),
                    p.getEffectiveFrom(), entry.lastDay(), entry.replaced(), p.getReason(), p.getCreatedBy(),
                    p.getCreatedOn());
        }
    }

    public record Added(Price price, AffectedCharges affectedCharges) {
    }

    @GetMapping
    public List<Price> list(@RequestParam Long chargePlanId) {
        return service.list(chargePlanId).stream().map(Price::of).toList();
    }

    @PostMapping
    public Added add(@Valid @RequestBody AddRequest request, Principal user) {
        UsagePriceService.AddedPrice added = service.add(request.chargePlanId(), request.usageType(),
                request.ratePerUnit(), request.effectiveFrom(), request.reason(), user.getName());
        return new Added(Price.of(added.entry()), added.affected());
    }
}
