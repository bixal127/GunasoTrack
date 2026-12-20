package com.gunasotrack.unit;

import com.gunasotrack.sla.time.BusinessCalendar;
import com.gunasotrack.sla.time.BusinessCalendar.Hours;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static com.gunasotrack.sla.time.BusinessTimeCalculator.addWorkingDuration;
import static com.gunasotrack.sla.time.BusinessTimeCalculator.workingDurationBetween;
import static java.time.Duration.ofHours;
import static java.time.Duration.ofMinutes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Working-time arithmetic with the municipality's usual week: Sunday to Friday 10:00–17:00 Nepal time, Saturday
 * off. In December 2026 the 18th is a Friday, the 19th a Saturday and the 20th a Sunday.
 */
class BusinessTimeCalculatorTest {

    private static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");

    private static BusinessCalendar calendar(LocalDate... holidays) {
        Map<DayOfWeek, Hours> week = new EnumMap<>(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            if (day != DayOfWeek.SATURDAY) {
                week.put(day, new Hours(LocalTime.of(10, 0), LocalTime.of(17, 0)));
            }
        }
        return BusinessCalendar.of(NEPAL, week, Set.of(holidays));
    }

    private static final BusinessCalendar WEEK = calendar();

    /** "2026-12-20T11:00" in Nepal time. */
    private static Instant at(String nepalTime) {
        return LocalDateTime.parse(nepalTime).atZone(NEPAL).toInstant();
    }

    @Test
    void theTestDatesAreTheWeekdaysTheTestsAssume() {
        assertThat(LocalDate.of(2026, 12, 18).getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
        assertThat(LocalDate.of(2026, 12, 19).getDayOfWeek()).isEqualTo(DayOfWeek.SATURDAY);
        assertThat(LocalDate.of(2026, 12, 20).getDayOfWeek()).isEqualTo(DayOfWeek.SUNDAY);
        assertThat(LocalDate.of(2027, 1, 1).getDayOfWeek()).isEqualTo(DayOfWeek.FRIDAY);
    }

    // ------------------------------------------------------------------ addWorkingDuration

    @Test
    void withinOneWorkingDay() {
        assertThat(addWorkingDuration(at("2026-12-20T11:00"), ofHours(2), WEEK)).isEqualTo(at("2026-12-20T13:00"));
    }

    @Test
    void beforeOpeningTheClockStartsAtOpening() {
        assertThat(addWorkingDuration(at("2026-12-20T08:00"), ofHours(1), WEEK)).isEqualTo(at("2026-12-20T11:00"));
    }

    @Test
    void afterClosingTheClockStartsTheNextWorkingMorning() {
        assertThat(addWorkingDuration(at("2026-12-20T18:30"), ofHours(1), WEEK)).isEqualTo(at("2026-12-21T11:00"));
    }

    @Test
    void aDeadlineEndingExactlyAtClosingIsClosingTime() {
        assertThat(addWorkingDuration(at("2026-12-20T15:00"), ofHours(2), WEEK)).isEqualTo(at("2026-12-20T17:00"));
    }

    @Test
    void theWeekendDayIsSkipped() {
        // Friday 16:00: one hour left on Friday, Saturday closed, one more hour on Sunday.
        assertThat(addWorkingDuration(at("2026-12-18T16:00"), ofHours(2), WEEK)).isEqualTo(at("2026-12-20T11:00"));
    }

    @Test
    void filedOnTheDayOffTheClockStartsOnTheNextWorkingDay() {
        assertThat(addWorkingDuration(at("2026-12-19T12:00"), ofMinutes(30), WEEK)).isEqualTo(at("2026-12-20T10:30"));
    }

    @Test
    void holidaysAreSkipped() {
        BusinessCalendar withHoliday = calendar(LocalDate.of(2026, 12, 21));   // a Monday
        assertThat(addWorkingDuration(at("2026-12-20T16:00"), ofHours(2), withHoliday)).isEqualTo(at("2026-12-22T11:00"));
    }

    @Test
    void longDeadlinesSpanSeveralDays() {
        // 7 working hours a day: 14 hours from Sunday morning ends Monday at closing, 15 hours on Tuesday.
        assertThat(addWorkingDuration(at("2026-12-20T10:00"), ofHours(14), WEEK)).isEqualTo(at("2026-12-21T17:00"));
        assertThat(addWorkingDuration(at("2026-12-20T10:00"), ofHours(15), WEEK)).isEqualTo(at("2026-12-22T11:00"));
        // Five working days of 7 hours from Friday afternoon, over a Saturday.
        assertThat(addWorkingDuration(at("2026-12-18T13:00"), ofHours(35), WEEK)).isEqualTo(at("2026-12-24T13:00"));
    }

    @Test
    void acrossTheEndOfTheMonthAndYearWithANewYearHoliday() {
        BusinessCalendar newYear = calendar(LocalDate.of(2027, 1, 1));
        // Thursday 31 Dec 16:00: 1 h left; 1 Jan holiday; 2 Jan Saturday; 3 Jan Sunday 10:00 + 1 h.
        assertThat(addWorkingDuration(at("2026-12-31T16:00"), ofHours(2), newYear)).isEqualTo(at("2027-01-03T11:00"));
    }

    @Test
    void minutesAreExact() {
        assertThat(addWorkingDuration(at("2026-12-20T16:59"), ofMinutes(2), WEEK)).isEqualTo(at("2026-12-21T10:01"));
    }

    @Test
    void theResultIsAnInstantSoTheTimeZoneIsApplied() {
        // 10:00 in Nepal (UTC+05:45) is 04:15 UTC.
        assertThat(addWorkingDuration(at("2026-12-20T08:00"), ofMinutes(1), WEEK))
                .isEqualTo(Instant.parse("2026-12-20T04:16:00Z"));
    }

    @Test
    void aTwentyFourSevenRuleCountsEveryHour() {
        assertThat(addWorkingDuration(at("2026-12-19T23:00"), ofHours(2), BusinessCalendar.ALWAYS_OPEN))
                .isEqualTo(at("2026-12-20T01:00"));
    }

    @Test
    void zeroAndNegativeDurations() {
        assertThat(addWorkingDuration(at("2026-12-19T23:00"), Duration.ZERO, WEEK)).isEqualTo(at("2026-12-19T23:00"));
        assertThatThrownBy(() -> addWorkingDuration(at("2026-12-20T11:00"), ofHours(-1), WEEK))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aCalendarWithoutWorkingDaysIsAnErrorNotAnEndlessLoop() {
        BusinessCalendar closed = BusinessCalendar.of(NEPAL, Map.of(), Set.of());
        assertThatThrownBy(() -> addWorkingDuration(at("2026-12-20T11:00"), ofHours(1), closed))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void daysCanHaveDifferentHours() {
        Map<DayOfWeek, Hours> week = new EnumMap<>(DayOfWeek.class);
        week.put(DayOfWeek.FRIDAY, new Hours(LocalTime.of(10, 0), LocalTime.of(15, 0)));
        week.put(DayOfWeek.SUNDAY, new Hours(LocalTime.of(9, 0), LocalTime.of(17, 0)));
        BusinessCalendar shortFriday = BusinessCalendar.of(NEPAL, week, Set.of());
        assertThat(addWorkingDuration(at("2026-12-18T14:00"), ofHours(2), shortFriday)).isEqualTo(at("2026-12-20T10:00"));
    }

    @Test
    void closingMustBeAfterOpening() {
        assertThatThrownBy(() -> new Hours(LocalTime.of(17, 0), LocalTime.of(10, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ workingDurationBetween

    @Test
    void partOfOneDay() {
        assertThat(workingDurationBetween(at("2026-12-20T11:00"), at("2026-12-20T13:30"), WEEK))
                .isEqualTo(ofMinutes(150));
    }

    @Test
    void overnightOnlyOfficeHoursCount() {
        assertThat(workingDurationBetween(at("2026-12-20T16:00"), at("2026-12-21T11:00"), WEEK)).isEqualTo(ofHours(2));
    }

    @Test
    void overTheWeekendDayAndAHoliday() {
        assertThat(workingDurationBetween(at("2026-12-18T16:00"), at("2026-12-20T11:00"), WEEK)).isEqualTo(ofHours(2));
        BusinessCalendar withHoliday = calendar(LocalDate.of(2026, 12, 21));
        assertThat(workingDurationBetween(at("2026-12-20T16:00"), at("2026-12-22T11:00"), withHoliday))
                .isEqualTo(ofHours(2));
    }

    @Test
    void timeOutsideOfficeHoursCountsAsNothing() {
        assertThat(workingDurationBetween(at("2026-12-19T09:00"), at("2026-12-19T18:00"), WEEK)).isZero();
        assertThat(workingDurationBetween(at("2026-12-20T17:30"), at("2026-12-21T09:30"), WEEK)).isZero();
    }

    @Test
    void anEmptyOrBackwardPeriodIsZero() {
        assertThat(workingDurationBetween(at("2026-12-20T13:00"), at("2026-12-20T13:00"), WEEK)).isZero();
        assertThat(workingDurationBetween(at("2026-12-20T13:00"), at("2026-12-20T11:00"), WEEK)).isZero();
    }

    @Test
    void aWholeYear() {
        // 2027 has 365 days and starts on a Friday, so it has 52 Saturdays: 313 working days of 7 hours.
        assertThat(workingDurationBetween(at("2027-01-01T00:00"), at("2028-01-01T00:00"), WEEK))
                .isEqualTo(ofHours(313 * 7));
    }

    @Test
    void twentyFourSevenBetween() {
        assertThat(workingDurationBetween(at("2026-12-19T09:00"), at("2026-12-20T09:00"), BusinessCalendar.ALWAYS_OPEN))
                .isEqualTo(ofHours(24));
    }

    @Test
    void addingThenMeasuringGivesBackTheSameDuration() {
        // Many random starts (any hour, any day) and durations, around holidays and the year end.
        BusinessCalendar cal = calendar(LocalDate.of(2026, 12, 25), LocalDate.of(2027, 1, 1));
        Random random = new Random(42);
        Instant base = at("2026-12-01T00:00");
        for (int i = 0; i < 2000; i++) {
            Instant start = base.plus(ofMinutes(random.nextInt(60 * 24 * 45)));
            Duration duration = ofMinutes(random.nextInt(60 * 7 * 15));
            Instant due = addWorkingDuration(start, duration, cal);
            assertThat(workingDurationBetween(start, due, cal)).as("from %s add %s", start, duration)
                    .isEqualTo(duration);
        }
    }
}
