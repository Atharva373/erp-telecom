package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.accounting.persistence.repository.JournalEntryRepository;
import com.atharva.erp_telecom.accounting.persistence.transactional.JournalEntryEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Demo helper so a REST client (Postman) can drive the Kafka-based flow. It is not part of
 * the product API: it only exists when photon.dev.endpoints.enabled=true, and it still
 * needs a JWT like every other endpoint.
 *
 * POST sends the body to the usage topic exactly as received (even malformed JSON, so the
 * dead-letter path can be demonstrated). The real flow, listener -> mediation -> rating ->
 * ledger, then runs unchanged. GET shows what that flow stored.
 */
// ADMIN only: it publishes usage events straight onto the billing topic.
@PreAuthorize("hasRole('ADMIN')")
@RestController
@RequestMapping("/dev/usage")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "photon.dev.endpoints.enabled", havingValue = "true")
public class DevUsageController {

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final MediatedUsageRepository mediatedUsageRepository;
    private final JournalEntryRepository journalEntryRepository;
    private final ObjectMapper objectMapper;
    private final UsageRetryService usageRetryService;

    @Value("${photon.usage.topic}")
    private String topic;

    @PostMapping(value = "/events", consumes = "*/*")
    public ResponseEntity<Map<String, Object>> publish(@RequestBody String body) throws Exception {
        // Key by subscriberId when it can be read, like a real producer, so one subscriber stays in one partition.
        String key = null;
        try {
            JsonNode subscriber = objectMapper.readTree(body).get("subscriberId");
            key = subscriber == null || subscriber.isNull() ? null : subscriber.asText();
        } catch (Exception ignored) {
            // malformed JSON is sent as is on purpose
        }
        SendResult<String, String> result = kafkaTemplate.send(topic, key, body).get(10, TimeUnit.SECONDS);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("topic", result.getRecordMetadata().topic());
        out.put("partition", result.getRecordMetadata().partition());
        out.put("offset", result.getRecordMetadata().offset());
        out.put("key", key);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(out);
    }

    /** Posts usage that has been RATED for more than 15 minutes. Safe to call again. */
    @PostMapping("/retries")
    public UsageRetryResult retryStuck() {
        return usageRetryService.retryStuck();
    }

    /** The newest version of the usage and, once posted, the journal entry with its lines. 404 until the listener has processed it. */
    @GetMapping("/status")
    @Transactional(readOnly = true)
    public ResponseEntity<Map<String, Object>> status(@RequestParam String sourceSystem,
                                                      @RequestParam String eventId) {
        return mediatedUsageRepository.findFirstBySourceSystemAndSourceEventIdOrderByVersionDesc(sourceSystem, eventId)
                .map(m -> ResponseEntity.ok(view(m)))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message", "Not processed yet (or sent to the dead-letter topic): "
                                + sourceSystem + ":" + eventId)));
    }

    private Map<String, Object> view(MediatedUsageEntity m) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("sourceSystem", m.getSourceSystem());
        out.put("eventId", m.getSourceEventId());
        out.put("version", m.getVersion());
        out.put("status", m.getStatus());
        out.put("companyCode", m.getCompanyCode());
        out.put("subscriberId", m.getSubscriberId());
        out.put("usageType", m.getUsageType());
        out.put("occurredAt", m.getOccurredAt());
        out.put("quantity", m.getQuantity());
        out.put("unit", m.getUnit());
        out.put("ratePerUnit", m.getRatePerUnit());
        out.put("amount", m.getAmount());
        out.put("currencyCode", m.getCurrencyCode());
        out.put("payloadMismatchCount", m.getPayloadMismatchCount());
        if (m.getJournalEntryId() != null) {
            journalEntryRepository.findById(m.getJournalEntryId()).ifPresent(j -> out.put("journal", journal(j)));
        }
        return out;
    }

    private Map<String, Object> journal(JournalEntryEntity j) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", j.getId());
        out.put("idempotencyKey", j.getIdempotencyKey());
        out.put("eventType", j.getEventType());
        out.put("postingDate", j.getPostingDate());
        out.put("financeProfileId", j.getFinanceProfileId());
        out.put("totalDebit", j.getTotalDebit());
        out.put("totalCredit", j.getTotalCredit());
        out.put("balanced", j.isBalanced());
        List<Map<String, Object>> lines = j.getLines().stream().map(l -> {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("account", l.getAccountCode());
            line.put("name", l.getAccountName());
            line.put("type", l.getEntryType());
            line.put("amount", l.getAmount());
            return line;
        }).toList();
        out.put("lines", lines);
        return out;
    }
}
