package com.gunasotrack.complaint.escalation;

import com.gunasotrack.sla.SlaClock.Deadline;
import com.gunasotrack.sla.SlaClock.Reading;
import com.gunasotrack.sla.SlaStatus;

import java.time.Duration;

/**
 * Which escalation level an SLA reading calls for (brief §7, design D7). Plain Java, unit-tested.
 * <ul>
 *   <li>1: at risk (75% of the time used)</li>
 *   <li>2: overdue</li>
 *   <li>3: critical, overdue on the fix deadline by at least {@code multiplier} times the fix time
 *       (2 by default: a 14-hour fix that is 28 working hours late)</li>
 * </ul>
 */
public final class EscalationPolicy {

    public static final int AT_RISK = 1;
    public static final int OVERDUE = 2;
    public static final int CRITICAL = 3;

    private EscalationPolicy() {
    }

    public static int levelFor(Reading reading, Duration resolutionBudget, double criticalMultiplier) {
        if (reading.status() == SlaStatus.BREACHED) {
            Duration overdue = reading.workingTimeLeft().negated();
            long criticalSeconds = (long) (resolutionBudget.toSeconds() * criticalMultiplier);
            boolean critical = reading.deadline() == Deadline.RESOLUTION && overdue.toSeconds() >= criticalSeconds;
            return critical ? CRITICAL : OVERDUE;
        }
        return reading.status() == SlaStatus.AT_RISK ? AT_RISK : 0;
    }
}
