package com.atharva.erp_telecom.mediation;

import com.atharva.erp_telecom.exception.custom_exceptions.RepairRefusedException;
import com.atharva.erp_telecom.exception.custom_exceptions.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/** Decisions on usage events that were resent with other content. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UsageConflictService {

    static final int MAX_LISTED = 100;

    private final UsageConflictRepository conflicts;

    /** The oldest undecided versions, at most {@link #MAX_LISTED}. */
    public List<OpenConflict> open() {
        return conflicts.findOpen(Limit.of(MAX_LISTED));
    }

    /** Keeps the version that was charged. No money moves. */
    public void dismiss(Long id, String reason, String by) {
        if (conflicts.dismiss(id, by, reason, Instant.now()) == 0) {
            UsageConflictEntity conflict = conflicts.findById(id)
                    .orElseThrow(() -> new ResourceNotFoundException("No usage conflict " + id));
            throw new RepairRefusedException("Conflict " + id + " is already " + conflict.getStatus());
        }
        log.info("Usage conflict {} dismissed by {}: {}", id, by, reason);
    }
}
