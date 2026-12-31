package com.atharva.erp_telecom.usage;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * One row per usage message that ended in the dead-letter topic (KDD-38). Kafka deletes old messages;
 * this table keeps them, so reconciliation can report them and a person can replay or discard them.
 * The message itself is evidence of what the source sent and never changes (KDD-52); only the replay
 * and discard columns do.
 *
 * The unique key is where the message stood in the original topic. The timestamp is part of it because
 * offsets restart at 0 when the topic is recreated, and offset alone would then hide a new rejection.
 */
@Getter
@Setter
@Entity
@Table(
        name = "rejected_usage",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_rejected_usage_position",
                columnNames = {"original_topic", "original_partition", "original_offset", "original_timestamp"}
        ),
        indexes = @Index(name = "ix_rejected_usage_source", columnList = "source_system, source_event_id")
)
public class RejectedUsageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "original_topic", nullable = false, length = 249)
    private String originalTopic;

    @Column(name = "original_partition", nullable = false)
    private int originalPartition;

    @Column(name = "original_offset", nullable = false)
    private long originalOffset;

    @Column(name = "original_timestamp", nullable = false)
    private Instant originalTimestamp;

    @Column(columnDefinition = "text")
    private String messageKey;

    /** The message as received, readable or not. */
    @Column(columnDefinition = "text")
    private String payload;

    /** NULL when the message is unreadable or carries no usable value. */
    @Column(name = "source_system", length = 64)
    private String sourceSystem;

    @Column(name = "source_event_id", length = 64)
    private String sourceEventId;

    @Column(columnDefinition = "text")
    private String reason;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant recordedOn;

    private Instant lastReplayedOn;

    /** What the last replay did: a UsageOutcome, or why the message was rejected again. */
    @Column(columnDefinition = "text")
    private String lastReplayResult;

    /** Set once a replay got this message through the pipeline; it is then never replayed again. */
    private Instant acceptedOn;

    private Instant discardedOn;

    private String discardedBy;

    @Column(columnDefinition = "text")
    private String discardReason;
}
