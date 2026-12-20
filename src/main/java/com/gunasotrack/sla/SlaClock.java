package com.gunasotrack.sla;

import com.gunasotrack.sla.time.BusinessCalendar;
import com.gunasotrack.sla.time.BusinessTimeCalculator;

import java.time.Duration;
import java.time.Instant;

/**
 * Reads the SLA clock of one deadline at a given moment (brief §6, design §5 and D5). Plain Java, unit-tested.
 *
 * <p>Time used = working time since the cycle started, minus working time spent on hold (earlier holds and the
 * current one, if any). Compared with the deadline's budget:
 * <ul>
 *   <li>under 75% used: {@link SlaStatus#ON_TRACK}</li>
 *   <li>75% or more: {@link SlaStatus#AT_RISK}</li>
 *   <li>all of it: {@link SlaStatus#BREACHED}</li>
 * </ul>
 * While on hold the clock stands still. Comparing used time with the budget (rather than only "now" with the due
 * time) is what makes that work: a deadline only moves when the complaint is resumed. Outside a hold, passing
 * the stored due time is always overdue as well.
 */
public final class SlaClock {

    public static final int AT_RISK_PERCENT = 75;

    /** Which of the two deadlines is running (design D5: first response until someone responds, then the fix). */
    public enum Deadline {
        FIRST_RESPONSE("First response"),
        RESOLUTION("Fix");

        private final String label;

        Deadline(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    /**
     * @param workingTimeLeft negative when overdue (by that much working time)
     */
    public record Reading(SlaStatus status, Deadline deadline, Instant dueAt, int percentUsed, Duration workingTimeLeft,
                          boolean paused) {
    }

    private SlaClock() {
    }

    /**
     * @param pausedBefore working time on hold in earlier holds of this cycle
     * @param pausedSince  when the current hold started, or null if not on hold
     */
    public static Reading read(Deadline deadline, Duration budget, Instant dueAt, Instant cycleStart,
                               Duration pausedBefore, Instant pausedSince, Instant now, BusinessCalendar calendar) {
        Instant clockStop = pausedSince != null ? pausedSince : now;
        Duration used = BusinessTimeCalculator.workingDurationBetween(cycleStart, clockStop, calendar)
                .minus(pausedBefore);
        if (used.isNegative()) {
            used = Duration.ZERO;
        }
        long budgetSeconds = Math.max(budget.toSeconds(), 1);
        int percent = (int) Math.min(used.toSeconds() * 100 / budgetSeconds, 999);
        Duration left = budget.minus(used);
        // The stored due time is what the citizen was told, so passing it always counts as overdue, even if the
        // calendar changed since it was set (for example a holiday added later).
        boolean pastDue = pausedSince == null && now.isAfter(dueAt);
        if (pastDue && !left.isNegative()) {
            left = BusinessTimeCalculator.workingDurationBetween(dueAt, now, calendar).negated();
            percent = Math.max(percent, 100);
        }
        SlaStatus status;
        if (pastDue || used.compareTo(budget) >= 0) {
            status = SlaStatus.BREACHED;
        } else if (percent >= AT_RISK_PERCENT) {
            status = SlaStatus.AT_RISK;
        } else {
            status = SlaStatus.ON_TRACK;
        }
        return new Reading(status, deadline, dueAt, percent, left, pausedSince != null);
    }
}
