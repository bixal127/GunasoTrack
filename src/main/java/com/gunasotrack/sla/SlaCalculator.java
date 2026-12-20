package com.gunasotrack.sla;

import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Works out a complaint's two deadlines from the SLA rule in force.
 *
 * <p><strong>Phase 3 stand-in:</strong> deadlines are counted in plain clock time (start + budget). Phase 5
 * replaces the body of {@link #deadlines} with working-time arithmetic (office hours and holidays, design §5),
 * without changing its callers.
 */
@Component
public class SlaCalculator {

    public Deadlines deadlines(SlaRule rule, Instant cycleStart) {
        return new Deadlines(cycleStart.plus(rule.getFirstResponse()), cycleStart.plus(rule.getResolution()));
    }

    public record Deadlines(Instant firstResponseDue, Instant resolutionDue) {
    }
}
