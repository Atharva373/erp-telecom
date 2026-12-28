package com.atharva.erp_telecom.demo;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/** The day that most years do not have. */
@Import(DemoOnLeapDayIntegrationTest.LeapDay.class)
class DemoOnLeapDayIntegrationTest extends DemoStoryTest {

    @TestConfiguration
    static class LeapDay {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(Instant.parse("2028-02-29T04:30:00Z"), ZoneId.of("Asia/Kolkata"));
        }
    }
}
