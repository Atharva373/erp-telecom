package com.atharva.erp_telecom.usage;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface RejectedUsageRepository extends JpaRepository<RejectedUsageEntity, Long> {

    boolean existsByOriginalTopicAndOriginalPartitionAndOriginalOffsetAndOriginalTimestamp(
            String originalTopic, int originalPartition, long originalOffset, Instant originalTimestamp);

    /** All messages of one event in the order they were sent. */
    List<RejectedUsageEntity> findBySourceSystemAndSourceEventIdOrderByOriginalTimestampAscIdAsc(
            String sourceSystem, String sourceEventId);

    /** Messages that check C1 counts: not discarded, and their event has not become usage. */
    @Query("""
            select r from RejectedUsageEntity r
            where r.discardedOn is null
              and not exists (select 1 from MediatedUsageEntity m
                              where m.sourceSystem = r.sourceSystem and m.sourceEventId = r.sourceEventId)
            order by r.id
            """)
    List<RejectedUsageEntity> findOpen(Limit limit);

    /** 0 when the message was discarded or accepted in the meantime. */
    @Modifying
    @Transactional
    @Query("""
            update RejectedUsageEntity r set r.lastReplayedOn = :now
            where r.id = :id and r.discardedOn is null and r.acceptedOn is null
            """)
    int startReplay(Long id, Instant now);

    @Modifying
    @Transactional
    @Query("update RejectedUsageEntity r set r.lastReplayResult = :result, r.acceptedOn = :acceptedOn where r.id = :id")
    void finishReplay(Long id, String result, Instant acceptedOn);

    /** One statement, so an event that became usage a moment ago cannot be discarded. Returns the messages discarded. */
    @Modifying
    @Transactional
    @Query("""
            update RejectedUsageEntity r set r.discardedOn = :now, r.discardedBy = :by, r.discardReason = :reason
            where r.sourceSystem = :sourceSystem and r.sourceEventId = :eventId and r.discardedOn is null
              and not exists (select 1 from MediatedUsageEntity m
                              where m.sourceSystem = r.sourceSystem and m.sourceEventId = r.sourceEventId)
            """)
    int discardEvent(String sourceSystem, String eventId, String by, String reason, Instant now);

    /** For a message without a usable event id only; the others are discarded per event. */
    @Modifying
    @Transactional
    @Query("""
            update RejectedUsageEntity r set r.discardedOn = :now, r.discardedBy = :by, r.discardReason = :reason
            where r.id = :id and (r.sourceSystem is null or r.sourceEventId is null) and r.discardedOn is null
            """)
    int discardUnreadable(Long id, String by, String reason, Instant now);
}
