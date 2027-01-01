package com.atharva.erp_telecom.usage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Entry point of the usage-to-cash flow. The value is read as a String and parsed here (UsageEventParser),
 * so malformed JSON becomes an InvalidUsageEventException and goes to the DLT instead of
 * failing inside the deserializer.
 *
 * Offsets are committed per record (spring.kafka.listener.ack-mode=record) only after this
 * method returns, i.e. after the database work has committed: at-least-once delivery.
 * Redelivery is made harmless by the pipeline's dedupe.
 *
 * Several workers read at once, each its own partitions. The key of a message is its subscriber, so one worker handles
 * all usage of a subscription, in order.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UsageEventListener {

    private final UsageEventParser parser;
    private final UsagePipeline pipeline;

    @KafkaListener(
            id = "usage-events",
            topics = "${photon.usage.topic}",
            groupId = "${photon.usage.group-id}",
            concurrency = "${photon.usage.workers:1}",
            autoStartup = "${photon.usage.listener.auto-startup:true}"
    )
    public void onMessage(ConsumerRecord<String, String> record) {
        UsageEvent event = parser.parse(record.value());
        UsageOutcome outcome = pipeline.handle(event);
        log.info("Usage event processed sourceTxId={}, outcome={}, partition={}, offset={}",
                event.sourceTransactionId(), outcome, record.partition(), record.offset());
    }
}
