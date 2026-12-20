package com.gunasotrack.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Every class that needs "now" asks the injected {@link Clock}, so tests can fix the time.
 * Times are stored in UTC; {@link ZoneId} is the municipality's zone used for office hours and display.
 */
@Configuration
public class TimeConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public ZoneId appZone(@Value("${app.time-zone}") String zone) {
        return ZoneId.of(zone);
    }
}
