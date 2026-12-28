package com.atharva.erp_telecom.demo;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** Counting back crosses a new year, from a month with 31 days. */
@Import(DemoOnTheLastOfJanuaryIntegrationTest.LastOfJanuary.class)
class DemoOnTheLastOfJanuaryIntegrationTest extends DemoStoryTest {

    @TestConfiguration
    static class LastOfJanuary {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2027-01-31T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }
}
