package com.atharva.erp_telecom.mediation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MediatedUsageRepository extends JpaRepository<MediatedUsageEntity, Long> {

    Optional<MediatedUsageEntity> findBySourceSystemAndSourceEventId(String sourceSystem, String sourceEventId);

    @Modifying
    @Query("UPDATE MediatedUsageEntity m SET m.status = :status, m.journalEntryId = :journalId WHERE m.id = :id")
    int updateStatus(@Param("id") Long id, @Param("status") MediationStatus status, @Param("journalId") Long journalId);

    @Modifying
    @Query("UPDATE MediatedUsageEntity m SET m.payloadMismatchCount = m.payloadMismatchCount + 1 WHERE m.id = :id")
    int incrementPayloadMismatch(@Param("id") Long id);
}
