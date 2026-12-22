package com.atharva.erp_telecom.reconciliation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReconciliationFindingRepository extends JpaRepository<ReconciliationFindingEntity, Long> {

    List<ReconciliationFindingEntity> findByRun_IdOrderById(Long runId);
}
