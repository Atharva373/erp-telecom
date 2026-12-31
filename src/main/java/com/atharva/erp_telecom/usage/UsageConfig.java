package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.exception.custom_exceptions.IllegalPostingRuleException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZoneId;

@Configuration
public class UsageConfig {

    public static final String DLT_SUFFIX = ".DLT";

    /** Why the message was rejected. Spring's own header only says that the listener method failed. */
    public static final String REJECTION_REASON_HEADER = "photon-rejection-reason";

    static String rejectionReason(Throwable e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        return cause.getClass().getSimpleName() + ": " + cause.getMessage();
    }

    /** Time zone that turns a usage instant into a posting date and period. */
    @Bean
    public ZoneId ledgerZone(@Value("${photon.ledger.zone:Asia/Kolkata}") String zone) {
        return ZoneId.of(zone);
    }

    /** "Now" for posting decisions. A bean, so a test can stand in January while December is closed. */
    @Bean
    public Clock ledgerClock(ZoneId ledgerZone) {
        return Clock.system(ledgerZone);
    }

    @Bean
    public NewTopic usageTopic(@Value("${photon.usage.topic}") String topic,
                               @Value("${photon.usage.partitions:3}") int partitions) {
        return TopicBuilder.name(topic).partitions(partitions).replicas(1).build();
    }

    /** Same partition count as the source topic: the recoverer publishes to the same partition number. */
    @Bean
    public NewTopic usageDeadLetterTopic(@Value("${photon.usage.topic}") String topic,
                                         @Value("${photon.usage.partitions:3}") int partitions) {
        return TopicBuilder.name(topic + DLT_SUFFIX).partitions(partitions).replicas(1).build();
    }

    /**
     * Spring Boot attaches this to every @KafkaListener container.
     * Transient failures (database down) are retried 3 times, 1 s apart; then, like
     * permanent failures, the record is published to "<topic>.DLT" and its offset committed,
     * so one bad record never blocks the partition.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (record, ex) -> new TopicPartition(record.topic() + DLT_SUFFIX, record.partition()));
        recoverer.setHeadersFunction((record, ex) -> new RecordHeaders()
                .add(REJECTION_REASON_HEADER, rejectionReason(ex).getBytes(StandardCharsets.UTF_8)));
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3L));
        handler.addNotRetryableExceptions(InvalidUsageEventException.class, IllegalPostingRuleException.class);
        return handler;
    }
}
