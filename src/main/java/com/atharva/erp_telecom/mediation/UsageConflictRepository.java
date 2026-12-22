package com.atharva.erp_telecom.mediation;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public interface UsageConflictRepository extends JpaRepository<UsageConflictEntity, Long> {

    /**
     * Saves a version once. Native because of ON CONFLICT: two deliveries can arrive together, and a failed
     * insert would abort the whole transaction in Postgres. Returns 0 when the version is known already.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO usage_conflict (source_system, source_event_id, payload_hash, company_code, subscriber_id,
                                        usage_type, quantity, unit, occurred_at, received_on, status)
            VALUES (:sourceSystem, :eventId, :payloadHash, :companyCode, :subscriberId,
                    :usageType, :quantity, :unit, :occurredAt, :receivedOn, 'OPEN')
            ON CONFLICT (source_system, source_event_id, payload_hash) DO NOTHING
            """)
    int saveIfNew(String sourceSystem, String eventId, String payloadHash, String companyCode, String subscriberId,
                  String usageType, BigDecimal quantity, String unit, Instant occurredAt, Instant receivedOn);

    @Query("""
            select new com.atharva.erp_telecom.mediation.OpenConflict(c, m)
            from UsageConflictEntity c
            join MediatedUsageEntity m on m.sourceSystem = c.sourceSystem and m.sourceEventId = c.sourceEventId
            where c.status = com.atharva.erp_telecom.mediation.ConflictStatus.OPEN
              and m.version = (select max(v.version) from MediatedUsageEntity v
                               where v.sourceSystem = m.sourceSystem and v.sourceEventId = m.sourceEventId)
            order by c.id
            """)
    List<OpenConflict> findOpen(Limit limit);

    /** Closes the conflict that asked for this content, if there is one: the charge now follows it. */
    @Modifying
    @Query("""
            update UsageConflictEntity c
            set c.status = com.atharva.erp_telecom.mediation.ConflictStatus.ACCEPTED,
                c.decidedOn = :now, c.decidedBy = :by, c.decisionReason = :reason
            where c.sourceSystem = :sourceSystem and c.sourceEventId = :eventId and c.payloadHash = :payloadHash
              and c.status = com.atharva.erp_telecom.mediation.ConflictStatus.OPEN
            """)
    int accept(String sourceSystem, String eventId, String payloadHash, String by, String reason, Instant now);

    /** 0 when the conflict does not exist or someone has decided it already. */
    @Modifying
    @Transactional
    @Query("""
            update UsageConflictEntity c
            set c.status = com.atharva.erp_telecom.mediation.ConflictStatus.DISMISSED,
                c.decidedOn = :now, c.decidedBy = :by, c.decisionReason = :reason
            where c.id = :id and c.status = com.atharva.erp_telecom.mediation.ConflictStatus.OPEN
            """)
    int dismiss(Long id, String by, String reason, Instant now);
}
