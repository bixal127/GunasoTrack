package com.gunasotrack.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * The application clock in demo mode: the system clock, which {@link DemoComplaintSeeder} winds back while it
 * creates the sample complaints. They then go through the real services at past moments, so their deadlines,
 * history, escalations and notifications are exactly what the application would have produced at that time.
 *
 * <p>Only the seeder moves it, once, while it fills an empty database at startup; it then puts it back. Outside
 * demo mode the application uses {@code Clock.systemUTC()} and this class is not used at all (see TimeConfig).
 */
public final class DemoClock extends Clock {

    private final Clock system = Clock.systemUTC();
    private volatile Duration behind = Duration.ZERO;

    /** From now on "now" is {@code moment} (and moves on with real time from there) until {@link #backToNow()}. */
    public void setTo(Instant moment) {
        behind = Duration.between(moment, system.instant());
    }

    public void backToNow() {
        behind = Duration.ZERO;
    }

    @Override
    public Instant instant() {
        return system.instant().minus(behind);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    /** {@code LocalDate.now(clock.withZone(zone))} must see the wound-back time too. */
    @Override
    public Clock withZone(ZoneId zone) {
        DemoClock owner = this;
        return new Clock() {
            @Override
            public Instant instant() {
                return owner.instant();
            }

            @Override
            public ZoneId getZone() {
                return zone;
            }

            @Override
            public Clock withZone(ZoneId other) {
                return owner.withZone(other);
            }
        };
    }
}
