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

    /** The system clock; in demo mode one the demo seeder can wind back while it creates sample complaints. */
    @Bean
    public Clock clock(@Value("${app.seed-demo-data:false}") boolean demoData,
                       @Value("${app.seed-demo-complaints:true}") boolean demoComplaints) {
        return demoData && demoComplaints ? new DemoClock() : Clock.systemUTC();
    }

    @Bean
    public ZoneId appZone(@Value("${app.time-zone}") String zone) {
        return ZoneId.of(zone);
    }
}
