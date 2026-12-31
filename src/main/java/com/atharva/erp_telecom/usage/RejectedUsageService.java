package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.mediation.MediationStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Settles rejected usage. A person fixes the cause and replays the event, or discards it with a reason.
 *
 * A replay calls the pipeline directly instead of publishing to Kafka again (KDD-51), so the caller sees
 * the result at once. Not @Transactional, for the same reason as UsagePipeline.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RejectedUsageService {

    static final int MAX_LISTED = 100;

    private final RejectedUsageRepository rejections;
    private final MediatedUsageRepository usage;
    private final UsageEventParser parser;
    private final UsagePipeline pipeline;

    /** The oldest messages that still need a decision, at most {@link #MAX_LISTED}. */
    public List<RejectedUsageEntity> open() {
        return rejections.findOpen(Limit.of(MAX_LISTED));
    }

    /**
     * Sends the event's saved messages through the pipeline in the order they were first sent, so the first
     * valid version is the one charged and a different later one counts as a conflict. A message that was
     * accepted before is left out: sending it again would count its conflict twice.
     */
    public ReplayResult replay(String sourceSystem, String eventId) {
        List<RejectedUsageEntity> messages = messagesOf(sourceSystem, eventId);
        List<ReplayResult.Message> results = new ArrayList<>();
        for (RejectedUsageEntity message : messages) {
            if (rejections.startReplay(message.getId(), Instant.now()) == 0) {
                continue;
            }
            try {
                UsageOutcome outcome = pipeline.handle(parser.parse(message.getPayload()));
                rejections.finishReplay(message.getId(), outcome.name(), Instant.now());
                results.add(new ReplayResult.Message(message.getId(), true, outcome.name()));
            } catch (RuntimeException e) {
                String reason = UsageConfig.rejectionReason(e);
                rejections.finishReplay(message.getId(), reason, null);
                results.add(new ReplayResult.Message(message.getId(), false, reason));
                if (!(e instanceof InvalidUsageEventException)) {
                    // Not the message's fault, so it may work later. Going on now would let a newer
                    // version overtake this one and become the version that is charged.
                    break;
                }
            }
        }
        if (results.isEmpty()) {
            throw new RepairRefusedException("Nothing to replay for " + sourceSystem + ":" + eventId
                    + ": every message was already accepted or discarded");
        }
        Optional<MediationStatus> status = usage.findStatus(sourceSystem, eventId);
        log.info("Rejected usage {}:{} replayed: {}", sourceSystem, eventId, results);
        return new ReplayResult(sourceSystem, eventId, status.isEmpty(), status.orElse(null), results);
    }

    /**
     * Marks every message of the event as never to be charged; returns how many. A message that arrives
     * after this is a new rejection and is reported again.
     */
    public int discardEvent(String sourceSystem, String eventId, String reason, String by) {
        int discarded = rejections.discardEvent(sourceSystem, eventId, by, reason, Instant.now());
        if (discarded == 0) {
            messagesOf(sourceSystem, eventId);   // 404 when there are none
            throw new RepairRefusedException(
                    sourceSystem + ":" + eventId + " was already discarded, or it has become usage");
        }
        log.info("Rejected usage {}:{} discarded by {}: {}", sourceSystem, eventId, by, reason);
        return discarded;
    }

    /** Discards one message that carries no usable event id, so it can only be named by its row id. */
    public void discardMessage(Long id, String reason, String by) {
        if (rejections.discardUnreadable(id, by, reason, Instant.now()) == 0) {
            RejectedUsageEntity message = rejections.findById(id)
                    .orElseThrow(() -> new ResourceNotFoundException("No rejected message " + id));
            throw new RepairRefusedException(message.getDiscardedOn() != null
                    ? "Message " + id + " was already discarded"
                    : "Message " + id + " belongs to event " + message.getSourceSystem() + ":"
                            + message.getSourceEventId() + "; discard the event");
        }
        log.info("Rejected message {} discarded by {}: {}", id, by, reason);
    }

    private List<RejectedUsageEntity> messagesOf(String sourceSystem, String eventId) {
        List<RejectedUsageEntity> messages =
                rejections.findBySourceSystemAndSourceEventIdOrderByOriginalTimestampAscIdAsc(sourceSystem, eventId);
        if (messages.isEmpty()) {
            throw new ResourceNotFoundException("No rejected usage " + sourceSystem + ":" + eventId);
        }
        return messages;
    }
}
