package com.atharva.erp_telecom.reconciliation;

import com.atharva.erp_telecom.usage.UsageConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Copies every dead-lettered usage message into rejected_usage. The message stays in the topic.
 * Redelivery is harmless: a message already saved is recognised by its original position.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RejectedUsageListener {

    private static final int MAX_ID_LENGTH = 64;

    /** What Spring puts in front of the cause in its own header, e.g. "Listener method 'public void ...' threw exception; ". */
    private static final Pattern SPRING_PREFIX = Pattern.compile("^Listener method .*? threw exception; ", Pattern.DOTALL);

    private final RejectedUsageRepository repository;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            id = "rejected-usage",
            topics = "${photon.usage.topic}" + UsageConfig.DLT_SUFFIX,
            groupId = "${photon.usage.group-id}-rejected",
            containerFactory = "rejectedUsageContainerFactory",
            autoStartup = "${photon.usage.listener.auto-startup:true}"
    )
    public void onMessage(ConsumerRecord<String, String> record) {
        // Without the recoverer's headers (a message put on the topic by hand), its own position is used.
        String topic = text(record, KafkaHeaders.DLT_ORIGINAL_TOPIC, record.topic());
        int partition = (int) number(record, KafkaHeaders.DLT_ORIGINAL_PARTITION, record.partition());
        long offset = number(record, KafkaHeaders.DLT_ORIGINAL_OFFSET, record.offset());
        Instant timestamp = Instant.ofEpochMilli(
                number(record, KafkaHeaders.DLT_ORIGINAL_TIMESTAMP, record.timestamp()));

        if (repository.existsByOriginalTopicAndOriginalPartitionAndOriginalOffsetAndOriginalTimestamp(
                topic, partition, offset, timestamp)) {
            return;
        }

        RejectedUsageEntity row = new RejectedUsageEntity();
        row.setOriginalTopic(topic);
        row.setOriginalPartition(partition);
        row.setOriginalOffset(offset);
        row.setOriginalTimestamp(timestamp);
        row.setMessageKey(storable(record.key()));
        row.setPayload(storable(record.value()));
        JsonNode event = readable(record.value());
        row.setSourceSystem(id(event, "sourceSystem"));
        row.setSourceEventId(id(event, "eventId"));
        row.setReason(storable(reason(record)));
        repository.save(row);
        log.warn("Usage message rejected: {}-{}@{}, sourceSystem={}, eventId={}, reason={}",
                topic, partition, offset, row.getSourceSystem(), row.getSourceEventId(), row.getReason());
    }

    private JsonNode readable(String json) {
        if (json == null) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException e) {
            return null; // expected: unreadable messages are one of the things that land here
        }
    }

    /** The id when the pipeline could have accepted it, else NULL; the payload column keeps the original. */
    private static String id(JsonNode event, String field) {
        JsonNode value = event == null ? null : event.get(field);
        if (value == null || !value.isValueNode() || value.isNull()) {
            return null;
        }
        String id = storable(value.asText());
        return id.isBlank() || id.length() > MAX_ID_LENGTH ? null : id;
    }

    /** Postgres text cannot hold the NUL character; one such message would otherwise be retried forever. */
    private static String storable(String value) {
        return value == null ? null : value.replace('\u0000', '\uFFFD');
    }

    /** Messages rejected before the reason header existed only carry Spring's, which starts with the listener's signature. */
    private static String reason(ConsumerRecord<?, ?> record) {
        String springReason = text(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE, null);
        return text(record, UsageConfig.REJECTION_REASON_HEADER,
                springReason == null ? null : SPRING_PREFIX.matcher(springReason).replaceFirst(""));
    }

    private static String text(ConsumerRecord<?, ?> record, String name, String fallback) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? fallback : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static long number(ConsumerRecord<?, ?> record, String name, long fallback) {
        Header header = record.headers().lastHeader(name);
        if (header == null || header.value() == null) {
            return fallback;
        }
        ByteBuffer bytes = ByteBuffer.wrap(header.value());
        return switch (header.value().length) {
            case Integer.BYTES -> bytes.getInt();
            case Long.BYTES -> bytes.getLong();
            default -> fallback;
        };
    }
}
