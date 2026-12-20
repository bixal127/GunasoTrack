package com.gunasotrack.sla;

import com.gunasotrack.sla.time.BusinessCalendar;
import com.gunasotrack.sla.time.BusinessCalendarProvider;
import com.gunasotrack.sla.time.BusinessTimeCalculator;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Works out a complaint's deadlines from the SLA rule it was filed under (design §5). A rule counts in office
 * hours (skipping days off and holidays) unless it is a 24/7 rule, which counts every hour.
 */
@Component
public class SlaCalculator {

    private final BusinessCalendarProvider calendars;

    public SlaCalculator(BusinessCalendarProvider calendars) {
        this.calendars = calendars;
    }

    /** Both deadlines of a new SLA cycle (filing, reopen or appeal), each measured from the cycle start (D6). */
    public Deadlines deadlines(SlaRule rule, Instant cycleStart) {
        BusinessCalendar calendar = calendars.forRule(rule);
        return new Deadlines(BusinessTimeCalculator.addWorkingDuration(cycleStart, rule.getFirstResponse(), calendar),
                BusinessTimeCalculator.addWorkingDuration(cycleStart, rule.getResolution(), calendar));
    }

    /**
     * How much of the time on hold counts, in the rule's working time: the resolution deadline moves by this much
     * on RESUME. A weekend on hold moves an office-hours deadline by nothing.
     */
    public Duration timeOnHold(SlaRule rule, Instant pausedAt, Instant resumedAt) {
        return BusinessTimeCalculator.workingDurationBetween(pausedAt, resumedAt, calendars.forRule(rule));
    }

    /**
     * Moves a deadline on by working time. Used on RESUME: the deadline is pushed back by the time on hold, counted
     * from the old deadline so that it lands inside office hours.
     */
    public Instant extend(SlaRule rule, Instant deadline, Duration workingTime) {
        return BusinessTimeCalculator.addWorkingDuration(deadline, workingTime, calendars.forRule(rule));
    }

    public record Deadlines(Instant firstResponseDue, Instant resolutionDue) {
    }
}
