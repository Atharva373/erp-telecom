package com.atharva.erp_telecom.usage;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Proves the JSON contract of topic usage.events.v1 parses into the UsageEvent record. */
class UsageEventJsonTest {

    // Same settings Spring Boot's auto-configured ObjectMapper uses (JavaTimeModule, ISO dates).
    private final ObjectMapper mapper = JsonMapper.builder()
            .findAndAddModules()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    @Test
    void contractExampleParses() throws Exception {
        String json = """
                {"schemaVersion":1,"eventId":"7f3c2a9e","sourceSystem":"SWITCH-PUNE-01","companyCode":"PHOTON_MH",
                 "subscriberId":"SUB-1001","usageType":"VOICE","quantity":"125","unit":"SECONDS",
                 "occurredAt":"2026-12-10T10:15:30Z"}
                """;

        UsageEvent e = mapper.readValue(json, UsageEvent.class);

        assertThat(e.quantity()).isEqualByComparingTo(new BigDecimal("125"));
        assertThat(e.usageType()).isEqualTo(UsageType.VOICE);
        assertThat(e.unit()).isEqualTo(UsageUnit.SECONDS);
        assertThat(e.occurredAt()).isEqualTo(Instant.parse("2026-12-10T10:15:30Z"));
        e.validate();
    }
}
