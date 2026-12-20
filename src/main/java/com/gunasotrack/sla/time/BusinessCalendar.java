package com.gunasotrack.sla.time;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * When the municipality is open: office hours for each day of the week, and holiday dates, in one time zone.
 * Immutable and free of Spring and the database, so {@link BusinessTimeCalculator} can be tested with any calendar.
 * {@link #ALWAYS_OPEN} is used for 24/7 SLA rules (for example emergencies).
 */
public final class BusinessCalendar {

    /** Opening and closing time on one day. Closing must be after opening. */
    public record Hours(LocalTime open, LocalTime close) {
        public Hours {
            if (!close.isAfter(open)) {
                throw new IllegalArgumentException("Closing time must be after opening time: " + open + "–" + close);
            }
        }
    }

    public static final BusinessCalendar ALWAYS_OPEN = new BusinessCalendar(ZoneId.of("UTC"), Map.of(), Set.of(), true);

    private final ZoneId zone;
    private final Map<DayOfWeek, Hours> week;
    private final Set<LocalDate> holidays;
    private final boolean alwaysOpen;

    private BusinessCalendar(ZoneId zone, Map<DayOfWeek, Hours> week, Set<LocalDate> holidays, boolean alwaysOpen) {
        this.zone = zone;
        this.week = week.isEmpty() ? Map.of() : new EnumMap<>(week);
        this.holidays = Set.copyOf(holidays);
        this.alwaysOpen = alwaysOpen;
    }

    /** @param week the working days only; a day not in the map is closed */
    public static BusinessCalendar of(ZoneId zone, Map<DayOfWeek, Hours> week, Set<LocalDate> holidays) {
        return new BusinessCalendar(zone, week, holidays, false);
    }

    /** The office hours on a date, or empty when the office is closed (a day off or a holiday). */
    public Optional<Hours> hoursOn(LocalDate date) {
        if (holidays.contains(date)) {
            return Optional.empty();
        }
        return Optional.ofNullable(week.get(date.getDayOfWeek()));
    }

    public boolean hasWorkingDays() {
        return !week.isEmpty();
    }

    public ZoneId zone() {
        return zone;
    }

    public boolean isAlwaysOpen() {
        return alwaysOpen;
    }
}
