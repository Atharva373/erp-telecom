package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.billing.CreditNoteEntity;
import com.atharva.erp_telecom.billing.CreditNoteRepository;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediationStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Corrects or cancels a wrong charge, with a credit note if it is on an invoice. A person's judgement, so never on a schedule (KDD-56). */
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/usage/corrections")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevUsageCorrectionController {

    private final UsageCorrectionService service;
    private final CreditNoteRepository creditNotes;

    /** The usage as it should have been sent. */
    public record Content(@NotBlank String companyCode, @NotBlank String subscriberId, @NotNull UsageType usageType,
                          @NotNull BigDecimal quantity, @NotNull UsageUnit unit, @NotNull Instant occurredAt) {
    }

    /** reRate is optional: without it the original rate stays. */
    public record CorrectRequest(@NotBlank String sourceSystem, @NotBlank String eventId, @NotNull Integer version,
                                 @NotNull @Valid Content corrected, boolean reRate,
                                 @NotBlank @Size(max = 500) String reason) {
        UsageEvent event() {
            return new UsageEvent(UsageEvent.SUPPORTED_SCHEMA_VERSION, eventId, sourceSystem, corrected.companyCode(),
                    corrected.subscriberId(), corrected.usageType(), corrected.quantity(), corrected.unit(),
                    corrected.occurredAt());
        }
    }

    public record CancelRequest(@NotBlank String sourceSystem, @NotBlank String eventId, @NotNull Integer version,
                                @NotBlank @Size(max = 500) String reason) {
    }

    /** One version of the charge. The last four fields say why it no longer counts, when it does not. */
    public record Version(int version, MediationStatus status, String subscriberId, BigDecimal quantity, UsageUnit unit,
                          BigDecimal ratePerUnit, BigDecimal amount, Long journalId, LocalDateTime postingDate,
                          LocalDateTime reversedOn, String reversedBy, String reason, String creditNoteNumber) {
        static Version of(MediatedUsageEntity m, UsageCorrectionEntity c, String creditNoteNumber) {
            return new Version(m.getVersion(), m.getStatus(), m.getSubscriberId(), m.getQuantity(), m.getUnit(),
                    m.getRatePerUnit(), m.getAmount(), m.getJournalEntryId(), m.getPostingDate(), m.getReversedOn(),
                    c == null ? null : c.getCorrectedBy(), c == null ? null : c.getReason(), creditNoteNumber);
        }
    }

    @PostMapping
    public CorrectionResult correct(@Valid @RequestBody CorrectRequest request, Principal user) {
        return service.correct(request.event(), request.version(), request.reRate(), request.reason(), user.getName());
    }

    /** Its own path, so that a correction with its content forgotten can never cancel a charge. */
    @PostMapping("/cancel")
    public CorrectionResult cancel(@Valid @RequestBody CancelRequest request, Principal user) {
        return service.cancel(request.sourceSystem(), request.eventId(), request.version(), request.reason(), user.getName());
    }

    /** Every version of one usage record, oldest first. */
    @GetMapping
    public List<Version> history(@RequestParam String sourceSystem, @RequestParam String eventId) {
        UsageCorrectionService.History history = service.history(sourceSystem, eventId);
        Map<Long, UsageCorrectionEntity> byOldVersion = history.corrections().stream()
                .collect(Collectors.toMap(UsageCorrectionEntity::getOldUsageId, Function.identity()));
        Map<Long, String> creditNoteNumbers = creditNotes.findByUsageIdIn(
                        history.versions().stream().map(MediatedUsageEntity::getId).toList()).stream()
                .collect(Collectors.toMap(CreditNoteEntity::getUsageId, CreditNoteEntity::getCreditNoteNumber));
        return history.versions().stream()
                .map(m -> Version.of(m, byOldVersion.get(m.getId()), creditNoteNumbers.get(m.getId()))).toList();
    }
}
