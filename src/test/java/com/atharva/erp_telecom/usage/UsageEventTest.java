package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.PayloadHash;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UsageEventTest {

    static UsageEvent event(String quantity) {
        return new UsageEvent(1, "evt-1", "SWITCH-PUNE-01", "PHOTON_MH", "SUB-1001",
                UsageType.VOICE, new BigDecimal(quantity), UsageUnit.SECONDS,
                Instant.parse("2026-12-10T10:15:30Z"));
    }

    @Test
    void validEventPasses() {
        assertThatCode(() -> event("125").validate()).doesNotThrowAnyException();
    }

    @Test
    void unknownSchemaVersionIsRejected() {
        UsageEvent e = new UsageEvent(2, "evt-1", "SWITCH-PUNE-01", "PHOTON_MH", "SUB-1001",
                UsageType.VOICE, BigDecimal.TEN, UsageUnit.SECONDS, Instant.now());
        assertThatThrownBy(e::validate).isInstanceOf(InvalidUsageEventException.class);
    }

    @Test
    void zeroQuantityIsRejected() {
        assertThatThrownBy(() -> event("0").validate()).isInstanceOf(InvalidUsageEventException.class);
    }

    @Test
    void sourceSystemWithKeySeparatorIsRejected() {
        UsageEvent e = new UsageEvent(1, "evt-1", "SWITCH:PUNE", "PHOTON_MH", "SUB-1001",
                UsageType.VOICE, BigDecimal.TEN, UsageUnit.SECONDS, Instant.now());
        assertThatThrownBy(e::validate).isInstanceOf(InvalidUsageEventException.class);
    }

    @Test
    void sourceTransactionIdCombinesSourceAndEventId() {
        assertThat(event("1").sourceTransactionId()).isEqualTo("SWITCH-PUNE-01:evt-1");
    }

    @Test
    void payloadHashIgnoresTrailingZerosButNotRealChanges() {
        assertThat(PayloadHash.of(event("125"))).isEqualTo(PayloadHash.of(event("125.000")));
        assertThat(PayloadHash.of(event("125"))).isNotEqualTo(PayloadHash.of(event("126")));
    }
}
