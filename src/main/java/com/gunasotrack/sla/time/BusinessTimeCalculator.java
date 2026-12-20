package com.gunasotrack.sla.time;

import com.gunasotrack.sla.time.BusinessCalendar.Hours;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Working-time arithmetic (brief §6): only office hours count, days off and holidays don't. Pure functions of
 * their arguments, so they are unit-tested in detail.
 *
 * <p>Both methods walk day by day through the calendar's time zone: on each day they take the part of the office
 * hours that falls inside the period. This is simple to follow and fast enough: a year is 366 small steps.
 */
public final class BusinessTimeCalculator {

    /** Stop after this many days without office hours, instead of looping forever on a calendar with none. */
    private static final int MAX_DAYS = 3 * 366;

    private BusinessTimeCalculator() {
    }

    /**
     * The moment when {@code duration} of working time has passed after {@code start}. Time outside office hours is
     * skipped: 2 hours from Friday 16:00 (closing at 17:00, Saturday off) is Sunday 11:00. A deadline that ends
     * exactly at closing time is closing time, not the next opening.
     */
    public static Instant addWorkingDuration(Instant start, Duration duration, BusinessCalendar calendar) {
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative");
        }
        if (calendar.isAlwaysOpen() || duration.isZero()) {
            return start.plus(duration);
        }
        Duration remaining = duration;
        LocalDateTime from = LocalDateTime.ofInstant(start, calendar.zone());
        for (int day = 0; day < MAX_DAYS; day++) {
            LocalDate date = from.toLocalDate().plusDays(day);
            Optional<Hours> hours = calendar.hoursOn(date);
            if (hours.isEmpty()) {
                continue;
            }
            // On the first day, start at the later of "now" and opening time; on later days, at opening time.
            LocalTime begin = day == 0 && from.toLocalTime().isAfter(hours.get().open())
                    ? from.toLocalTime() : hours.get().open();
            if (!begin.isBefore(hours.get().close())) {
                continue;   // already closed for the day
            }
            Duration available = Duration.between(begin, hours.get().close());
            if (remaining.compareTo(available) <= 0) {
                return ZonedDateTime.of(date, begin, calendar.zone()).plus(remaining).toInstant();
            }
            remaining = remaining.minus(available);
        }
        throw new IllegalStateException("The office calendar has no working hours in the next " + MAX_DAYS + " days.");
    }

    /** How much working time lies between {@code from} and {@code to}. Zero if {@code to} is not after {@code from}. */
    public static Duration workingDurationBetween(Instant from, Instant to, BusinessCalendar calendar) {
        if (!to.isAfter(from)) {
            return Duration.ZERO;
        }
        if (calendar.isAlwaysOpen()) {
            return Duration.between(from, to);
        }
        LocalDate firstDay = LocalDate.ofInstant(from, calendar.zone());
        LocalDate lastDay = LocalDate.ofInstant(to, calendar.zone());
        Duration total = Duration.ZERO;
        for (LocalDate date = firstDay; !date.isAfter(lastDay); date = date.plusDays(1)) {
            Optional<Hours> hours = calendar.hoursOn(date);
            if (hours.isEmpty()) {
                continue;
            }
            // The overlap of this day's office hours with the period.
            Instant open = ZonedDateTime.of(date, hours.get().open(), calendar.zone()).toInstant();
            Instant close = ZonedDateTime.of(date, hours.get().close(), calendar.zone()).toInstant();
            Instant overlapStart = from.isAfter(open) ? from : open;
            Instant overlapEnd = to.isBefore(close) ? to : close;
            if (overlapEnd.isAfter(overlapStart)) {
                total = total.plus(Duration.between(overlapStart, overlapEnd));
            }
        }
        return total;
    }
}
