package com.atharva.erp_telecom.mediation;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface MediatedUsageRepository extends JpaRepository<MediatedUsageEntity, Long> {

    /** The newest version, which is the only one that can still be charged. */
    Optional<MediatedUsageEntity> findFirstBySourceSystemAndSourceEventIdOrderByVersionDesc(
            String sourceSystem, String sourceEventId);

    List<MediatedUsageEntity> findBySourceSystemAndSourceEventIdOrderByVersion(String sourceSystem, String sourceEventId);

    boolean existsBySourceSystemAndSourceEventIdAndPayloadHash(String sourceSystem, String sourceEventId, String payloadHash);

    /** Locks the row until commit, so a second correction or the bill run waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select m from MediatedUsageEntity m
        where m.sourceSystem = :sourceSystem and m.sourceEventId = :eventId and m.version = :version
    """)
    Optional<MediatedUsageEntity> findVersionForUpdate(String sourceSystem, String eventId, int version);

    /** The status in the database. An entity could be a copy from before markPosted, which updates past the session. */
    @Query("""
        select m.status from MediatedUsageEntity m
        where m.sourceSystem = :sourceSystem and m.sourceEventId = :eventId
          and m.version = (select max(v.version) from MediatedUsageEntity v
                           where v.sourceSystem = m.sourceSystem and v.sourceEventId = m.sourceEventId)
    """)
    Optional<MediationStatus> findStatus(String sourceSystem, String eventId);

    /** One page of rows in a status that were created before a moment, continuing after an id. */
    List<MediatedUsageEntity> findByStatusAndCreatedOnBeforeAndIdGreaterThanOrderById(
            MediationStatus status, LocalDateTime createdBefore, Long afterId, Limit limit);

    @Modifying
    @Query("""
        UPDATE MediatedUsageEntity m
        SET m.status = com.atharva.erp_telecom.mediation.MediationStatus.POSTED,
            m.journalEntryId = :journalId, m.postingDate = :postingDate
        WHERE m.id = :id AND m.status = com.atharva.erp_telecom.mediation.MediationStatus.RATED
    """)
    int markPosted(@Param("id") Long id, @Param("journalId") Long journalId,
                   @Param("postingDate") LocalDateTime postingDate);

    /**
     * Usage the bill run should put on this billing account's invoice: posted to the ledger, not yet
     * billed, and used on or before the cycle end. No lower bound, so late usage from an earlier
     * cycle is billed now instead of being lost (KDD-24).
     */
    @Query("""
        SELECT m FROM MediatedUsageEntity m
        WHERE m.financeProfileId = :financeProfileId
          AND m.status = com.atharva.erp_telecom.mediation.MediationStatus.POSTED
          AND m.billedInvoiceId IS NULL
          AND m.occurredAt < :usedBefore
        ORDER BY m.occurredAt
    """)
    List<MediatedUsageEntity> findUnbilled(@Param("financeProfileId") Long financeProfileId,
                                           @Param("usedBefore") Instant usedBefore);

    /**
     * Marks usage as billed, only where it is still unbilled. Returns how many rows changed: fewer than
     * asked means another bill run got there first, and the caller rolls back.
     */
    @Modifying
    @Query("""
        UPDATE MediatedUsageEntity m
        SET m.status = com.atharva.erp_telecom.mediation.MediationStatus.BILLED, m.billedInvoiceId = :invoiceId
        WHERE m.id IN :ids
          AND m.status = com.atharva.erp_telecom.mediation.MediationStatus.POSTED
          AND m.billedInvoiceId IS NULL
    """)
    int markBilled(@Param("ids") List<Long> ids, @Param("invoiceId") Long invoiceId);

    @Modifying
    @Query("UPDATE MediatedUsageEntity m SET m.payloadMismatchCount = m.payloadMismatchCount + 1 WHERE m.id = :id")
    int incrementPayloadMismatch(@Param("id") Long id);
}
