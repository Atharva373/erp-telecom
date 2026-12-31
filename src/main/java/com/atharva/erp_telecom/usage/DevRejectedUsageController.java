package com.atharva.erp_telecom.usage;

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

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Lists, replays and discards rejected usage. Each is a person's judgement, so there is no schedule for it
 * (KDD-56). Like the other /dev endpoints it only exists when photon.dev.endpoints.enabled=true.
 */
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/usage/rejected")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevRejectedUsageController {

    private final RejectedUsageService service;

    public record ReplayRequest(@NotBlank String sourceSystem, @NotBlank String eventId) {
    }

    public record DiscardEventRequest(@NotBlank String sourceSystem, @NotBlank String eventId,
                                      @NotBlank @Size(max = 500) String reason) {
    }

    public record DiscardMessageRequest(@NotBlank @Size(max = 500) String reason) {
    }

    public record OpenMessage(Long messageId, String sourceSystem, String eventId, Instant sentOn, String reason,
                              Instant lastReplayedOn, String lastReplayResult, String payload) {
        static OpenMessage of(RejectedUsageEntity r) {
            return new OpenMessage(r.getId(), r.getSourceSystem(), r.getSourceEventId(), r.getOriginalTimestamp(),
                    r.getReason(), r.getLastReplayedOn(), r.getLastReplayResult(), r.getPayload());
        }
    }

    /** The oldest messages that still need a replay or a discard, at most 100. */
    @GetMapping
    public List<OpenMessage> open() {
        return service.open().stream().map(OpenMessage::of).toList();
    }

    /** 200 also when the event is rejected again: the answer then has open=true and the new reason. */
    @PostMapping("/replays")
    public ReplayResult replay(@Valid @RequestBody ReplayRequest request) {
        return service.replay(request.sourceSystem(), request.eventId());
    }

    @PostMapping("/discards")
    public Map<String, Object> discardEvent(@Valid @RequestBody DiscardEventRequest request, Principal user) {
        return Map.of("messagesDiscarded", service.discardEvent(
                request.sourceSystem(), request.eventId(), request.reason(), user.getName()));
    }

    /** For a message without a readable event id, which C1 reports as rejected:message:{id}. */
    @PostMapping("/messages/{id}/discard")
    public Map<String, Object> discardMessage(@PathVariable Long id, @Valid @RequestBody DiscardMessageRequest request,
                                              Principal user) {
        service.discardMessage(id, request.reason(), user.getName());
        return Map.of("messagesDiscarded", 1);
    }
}
