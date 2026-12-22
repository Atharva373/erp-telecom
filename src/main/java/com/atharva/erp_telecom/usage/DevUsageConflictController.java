package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.OpenConflict;
import com.atharva.erp_telecom.mediation.UsageConflictEntity;
import com.atharva.erp_telecom.mediation.UsageConflictService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Lists usage that was resent with other content, and dismisses a version that is not the right one. */
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/usage/conflicts")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevUsageConflictController {

    private final UsageConflictService service;

    public record DismissRequest(@NotBlank @Size(max = 500) String reason) {
    }

    /** The fields that change what we charge, the same ones PayloadHash compares. */
    public record Version(String companyCode, String subscriberId, UsageType usageType, BigDecimal quantity,
                          UsageUnit unit, Instant occurredAt) {
        static Version of(MediatedUsageEntity m) {
            return new Version(m.getCompanyCode(), m.getSubscriberId(), m.getUsageType(), m.getQuantity(),
                    m.getUnit(), m.getOccurredAt());
        }

        /** Null when the content was never stored. */
        static Version of(UsageConflictEntity c) {
            return c.getQuantity() == null ? null : new Version(c.getCompanyCode(), c.getSubscriberId(),
                    c.getUsageType(), c.getQuantity(), c.getUnit(), c.getOccurredAt());
        }
    }

    public record Conflict(Long id, String sourceSystem, String eventId, Instant receivedOn,
                           BigDecimal chargedAmount, Version charged, Version received) {
        static Conflict of(OpenConflict o) {
            UsageConflictEntity c = o.received();
            return new Conflict(c.getId(), c.getSourceSystem(), c.getSourceEventId(), c.getReceivedOn(),
                    o.charged().getAmount(), Version.of(o.charged()), Version.of(c));
        }
    }

    /** The oldest undecided versions beside what was charged, at most 100. */
    @GetMapping
    public List<Conflict> open() {
        return service.open().stream().map(Conflict::of).toList();
    }

    @PostMapping("/{id}/dismiss")
    public Map<String, Object> dismiss(@PathVariable Long id, @Valid @RequestBody DismissRequest request, Principal user) {
        service.dismiss(id, request.reason(), user.getName());
        return Map.of("id", id, "status", "DISMISSED");
    }
}
