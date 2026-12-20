package com.gunasotrack.unit;

import com.gunasotrack.sla.SlaClock;
import com.gunasotrack.sla.SlaClock.Deadline;
import com.gunasotrack.sla.SlaClock.Reading;
import com.gunasotrack.sla.SlaStatus;
import com.gunasotrack.sla.time.BusinessCalendar;
import com.gunasotrack.sla.time.BusinessCalendar.Hours;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import static java.time.Duration.ofHours;
import static java.time.Duration.ofMinutes;
import static org.assertj.core.api.Assertions.assertThat;

/** SLA status from time used (brief §6): under 75% on track, from 75% at risk, all of it breached. */
class SlaClockTest {

    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");
    private static final BusinessCalendar WEEK;

    static {
        Map<DayOfWeek, Hours> week = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day != DayOfWeek.SATURDAY) {
                week.put(day, new Hours(LocalTime.of(10, 0), LocalTime.of(17, 0)));
            }
        }
        WEEK = BusinessCalendar.of(NEPAL, week, Set.of());
    }

    private static Instant at(String nepalTime) {
        return LocalDateTime.parse(nepalTime).atZone(NEPAL).toInstant();
    }

    /** A 4-hour deadline started Sunday 20 Dec 2026 at 10:00, read at {@code now}. */
    private static Reading fourHours(String now) {
        return SlaClock.read(Deadline.RESOLUTION, ofHours(4), at("2026-12-20T14:00"), at("2026-12-20T10:00"),
                Duration.ZERO, null, at(now), WEEK);
    }

    @Test
    void underThreeQuartersIsOnTrack() {
        Reading r = fourHours("2026-12-20T12:59");
        assertThat(r.status()).isEqualTo(SlaStatus.ON_TRACK);
        assertThat(r.percentUsed()).isEqualTo(74);
        assertThat(r.workingTimeLeft()).isEqualTo(ofMinutes(61));
    }

    @Test
    void fromThreeQuartersItIsAtRisk() {
        assertThat(fourHours("2026-12-20T13:00").status()).isEqualTo(SlaStatus.AT_RISK);
        assertThat(fourHours("2026-12-20T13:59").status()).isEqualTo(SlaStatus.AT_RISK);
    }

    @Test
    void atTheDeadlineItIsBreachedAndTheOverdueTimeIsNegative() {
        assertThat(fourHours("2026-12-20T14:00").status()).isEqualTo(SlaStatus.BREACHED);
        Reading late = fourHours("2026-12-21T11:00");   // 3 h on Sunday after the deadline, 1 h on Monday
        assertThat(late.status()).isEqualTo(SlaStatus.BREACHED);
        assertThat(late.workingTimeLeft()).isEqualTo(ofHours(-4));
        assertThat(late.percentUsed()).isEqualTo(200);
    }

    @Test
    void nightsAndDaysOffDoNotUseUpTheBudget() {
        // Filed Friday 16:00 with 4 hours: Friday 1 h, then nothing until Sunday 10:00.
        Reading r = SlaClock.read(Deadline.FIRST_RESPONSE, ofHours(4), at("2026-12-20T13:00"), at("2026-12-18T16:00"),
                Duration.ZERO, null, at("2026-12-19T15:00"), WEEK);
        assertThat(r.status()).isEqualTo(SlaStatus.ON_TRACK);
        assertThat(r.percentUsed()).isEqualTo(25);
        assertThat(r.deadline()).isEqualTo(Deadline.FIRST_RESPONSE);
    }

    @Test
    void whileOnHoldTheClockStandsStill() {
        // Put on hold at 11:00 (1 h used); read much later: still 1 h used, even past the original due time.
        Reading r = SlaClock.read(Deadline.RESOLUTION, ofHours(4), at("2026-12-20T14:00"), at("2026-12-20T10:00"),
                Duration.ZERO, at("2026-12-20T11:00"), at("2026-12-21T16:00"), WEEK);
        assertThat(r.paused()).isTrue();
        assertThat(r.status()).isEqualTo(SlaStatus.ON_TRACK);
        assertThat(r.workingTimeLeft()).isEqualTo(ofHours(3));
    }

    @Test
    void earlierHoldsAreNotCounted() {
        // 3 h of working time passed, 2 h of it on hold earlier: 1 h used.
        Reading r = SlaClock.read(Deadline.RESOLUTION, ofHours(4), at("2026-12-20T16:00"), at("2026-12-20T10:00"),
                ofHours(2), null, at("2026-12-20T13:00"), WEEK);
        assertThat(r.percentUsed()).isEqualTo(25);
        assertThat(r.status()).isEqualTo(SlaStatus.ON_TRACK);
    }

    @Test
    void passingTheStoredDueTimeIsOverdueEvenIfTheCalendarChangedSince() {
        // Due Sunday 14:00 was set; then Sunday was made a holiday. Little working time has been used since,
        // but the citizen was told 14:00, so at 15:00 it is overdue (by working time after 14:00: none on a holiday).
        BusinessCalendar sundayOff = BusinessCalendar.of(NEPAL, Map.of(DayOfWeek.MONDAY,
                new Hours(LocalTime.of(10, 0), LocalTime.of(17, 0))), Set.of());
        Reading r = SlaClock.read(Deadline.RESOLUTION, ofHours(4), at("2026-12-20T14:00"), at("2026-12-20T10:00"),
                Duration.ZERO, null, at("2026-12-21T11:00"), sundayOff);
        assertThat(r.status()).isEqualTo(SlaStatus.BREACHED);
        assertThat(r.percentUsed()).isEqualTo(100);
        assertThat(r.workingTimeLeft()).isEqualTo(ofHours(-1));   // Monday 10:00–11:00
    }

    @Test
    void aTwentyFourSevenDeadlineCountsTheNight() {
        Reading r = SlaClock.read(Deadline.RESOLUTION, ofHours(4), at("2026-12-20T02:00"), at("2026-12-19T22:00"),
                Duration.ZERO, null, at("2026-12-20T01:00"), BusinessCalendar.ALWAYS_OPEN);
        assertThat(r.status()).isEqualTo(SlaStatus.AT_RISK);
        assertThat(r.percentUsed()).isEqualTo(75);
    }
}
