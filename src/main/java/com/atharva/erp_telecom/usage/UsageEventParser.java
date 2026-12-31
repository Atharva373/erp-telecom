package com.atharva.erp_telecom.usage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Reads a usage message. Shared by the listener and the replay, so both accept and reject the same messages. */
@Component
@RequiredArgsConstructor
public class UsageEventParser {

    private final ObjectMapper objectMapper;

    public UsageEvent parse(String json) {
        if (json == null || json.isBlank()) {
            throw new InvalidUsageEventException("Empty usage message");
        }
        try {
            return objectMapper.readValue(json, UsageEvent.class);
        } catch (JsonProcessingException e) {
            throw new InvalidUsageEventException("Unreadable usage message: " + e.getOriginalMessage(), e);
        }
    }
}
