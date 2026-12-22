package com.atharva.erp_telecom.usage;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface UsageCorrectionRepository extends JpaRepository<UsageCorrectionEntity, Long> {

    List<UsageCorrectionEntity> findByOldUsageIdIn(Collection<Long> oldUsageIds);
}
