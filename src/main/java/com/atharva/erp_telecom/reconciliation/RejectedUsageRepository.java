package com.atharva.erp_telecom.reconciliation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public interface RejectedUsageRepository extends JpaRepository<RejectedUsageEntity, Long> {

    boolean existsByOriginalTopicAndOriginalPartitionAndOriginalOffsetAndOriginalTimestamp(
            String originalTopic, int originalPartition, long originalOffset, Instant originalTimestamp);
}
