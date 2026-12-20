package com.atharva.erp_telecom.usage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Entry point of the usage-to-cash flow. The value is read as a String and parsed here,
 * so malformed JSON becomes an InvalidUsageEventException and goes to the DLT instead of
 * failing inside the deserializer.
 *
 * Offsets are committed per record (spring.kafka.listener.ack-mode=record) only after this
 * method returns, i.e. after the database work has committed: at-least-once delivery.
 * Redelivery is made harmless by the pipeline's dedupe.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UsageEventListener {

    private final ObjectMapper objectMapper;
    private final UsagePipeline pipeline;

    @KafkaListener(
            id = "usage-events",
            topics = "${photon.usage.topic}",
            groupId = "${photon.usage.group-id}",
            autoStartup = "${photon.usage.listener.auto-startup:true}"
    )
    public void onMessage(ConsumerRecord<String, String> record) {
        UsageEvent event = parse(record.value());
        UsageOutcome outcome = pipeline.handle(event);
        log.info("Usage event processed sourceTxId={}, outcome={}, partition={}, offset={}",
                event.sourceTransactionId(), outcome, record.partition(), record.offset());
    }

    private UsageEvent parse(String json) {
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
