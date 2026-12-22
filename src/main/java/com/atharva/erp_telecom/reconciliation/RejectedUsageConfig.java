package com.atharva.erp_telecom.reconciliation;

import org.springframework.boot.autoconfigure.kafka.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration
public class RejectedUsageConfig {

    /**
     * Container factory for the dead-letter listener only. The shared error handler gives up after three
     * retries and publishes to "<topic>.DLT", which here would be ".DLT.DLT" where nobody looks. A
     * rejection must not be lost, so this one retries until the save works, 1 s to 60 s apart.
     *
     * The handler is deliberately not a bean: Spring Boot applies a CommonErrorHandler bean to every
     * listener only while there is exactly one.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<Object, Object> rejectedUsageContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<Object, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        ExponentialBackOff backOff = new ExponentialBackOff(1000L, 2.0);
        backOff.setMaxInterval(60_000L);
        factory.setCommonErrorHandler(new DefaultErrorHandler(backOff));
        return factory;
    }
}
