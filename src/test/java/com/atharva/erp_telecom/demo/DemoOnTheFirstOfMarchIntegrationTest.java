package com.atharva.erp_telecom.demo;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** The second cycle closed yesterday, on 28 February. */
@Import(DemoOnTheFirstOfMarchIntegrationTest.FirstOfMarch.class)
class DemoOnTheFirstOfMarchIntegrationTest extends DemoStoryTest {

    @TestConfiguration
    static class FirstOfMarch {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-03-01T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }
}
