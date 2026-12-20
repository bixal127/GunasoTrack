package com.gunasotrack.sla.time;

import com.gunasotrack.sla.Holiday;
import com.gunasotrack.sla.HolidayRepository;
import com.gunasotrack.sla.OfficeHours;
import com.gunasotrack.sla.OfficeHoursRepository;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.time.BusinessCalendar.Hours;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The office calendar from the database, kept in memory because every deadline and every SLA status needs it.
 * {@code CalendarService} calls {@link #refresh()} after an admin changes office hours or holidays (after the
 * change is committed). As a safety net for a second app instance, the copy is also reloaded every 10 minutes.
 */
@Component
public class BusinessCalendarProvider {

    private static final Duration MAX_AGE = Duration.ofMinutes(10);

    private final OfficeHoursRepository officeHours;
    private final HolidayRepository holidays;
    private final ZoneId zone;
    private final Clock clock;

    private record Loaded(BusinessCalendar calendar, Instant at) {
    }

    private volatile Loaded loaded;

    public BusinessCalendarProvider(OfficeHoursRepository officeHours, HolidayRepository holidays, ZoneId appZone,
                                    Clock clock) {
        this.officeHours = officeHours;
        this.holidays = holidays;
        this.zone = appZone;
        this.clock = clock;
    }

    /** The calendar an SLA rule counts in: office hours, or every hour for a 24/7 rule. */
    public BusinessCalendar forRule(SlaRule rule) {
        return rule.isUseBusinessHours() ? current() : BusinessCalendar.ALWAYS_OPEN;
    }

    public BusinessCalendar current() {
        Loaded copy = loaded;
        if (copy == null || copy.at().plus(MAX_AGE).isBefore(clock.instant())) {
            copy = load();
            loaded = copy;
        }
        return copy.calendar();
    }

    /** Forget the copy; the next call loads the calendar again. */
    public void refresh() {
        loaded = null;
    }

    private Loaded load() {
        Map<DayOfWeek, Hours> week = new EnumMap<>(DayOfWeek.class);
        for (OfficeHours day : officeHours.findAll()) {
            if (day.isWorking()) {
                week.put(day.getDay(), new Hours(day.getOpenTime(), day.getCloseTime()));
            }
        }
        Set<LocalDate> holidayDates = holidays.findAll().stream().map(Holiday::getDate).collect(Collectors.toSet());
        return new Loaded(BusinessCalendar.of(zone, week, holidayDates), clock.instant());
    }
}
