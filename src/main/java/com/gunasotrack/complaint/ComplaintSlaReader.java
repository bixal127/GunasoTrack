package com.gunasotrack.complaint;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.sla.SlaClock;
import com.gunasotrack.sla.SlaClock.Deadline;
import com.gunasotrack.sla.SlaClock.Reading;
import com.gunasotrack.sla.SlaRule;
import com.gunasotrack.sla.SlaStatus;
import com.gunasotrack.sla.time.BusinessCalendarProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * A complaint's SLA clock right now. The stored {@code sla_status} is a snapshot (updated on every transition, and
 * by the scheduler from Phase 6); pages and the API show this live reading instead, so "at risk" appears the moment
 * the 75% mark passes.
 */
@Component
public class ComplaintSlaReader {

    /** Statuses in which a deadline is running. Resolved and closed complaints have their final MET or MISSED. */
    private static final Set<ComplaintStatus> RUNNING = Set.of(ComplaintStatus.NEW, ComplaintStatus.ASSIGNED,
            ComplaintStatus.IN_PROGRESS, ComplaintStatus.ON_HOLD, ComplaintStatus.REOPENED);

    private final BusinessCalendarProvider calendars;

    public ComplaintSlaReader(BusinessCalendarProvider calendars) {
        this.calendars = calendars;
    }

    /**
     * The status to show: the live one while a deadline runs, the final MET or MISSED once resolved, and null
     * when there is none (rejected or merged complaints, which no deadline applies to any more).
     */
    public SlaStatus liveStatus(Complaint c, Instant now) {
        Optional<Reading> reading = read(c, now);
        if (reading.isPresent()) {
            return reading.get().status();
        }
        return c.getSlaStatus() == SlaStatus.MET || c.getSlaStatus() == SlaStatus.MISSED ? c.getSlaStatus() : null;
    }

    /** Empty when no deadline is running (resolved, closed, rejected or merged). */
    public Optional<Reading> read(Complaint c, Instant now) {
        if (!RUNNING.contains(c.getStatus())) {
            return Optional.empty();
        }
        SlaRule rule = c.getSlaRule();
        if (c.getFirstRespondedAt() == null) {
            return Optional.of(SlaClock.read(Deadline.FIRST_RESPONSE, rule.getFirstResponse(), c.getFirstResponseDueAt(),
                    c.getSlaCycleStartedAt(), Duration.ZERO, null, now, calendars.forRule(rule)));
        }
        return Optional.of(SlaClock.read(Deadline.RESOLUTION, rule.getResolution(), c.getResolutionDueAt(),
                c.getSlaCycleStartedAt(), Duration.ofMinutes(c.getPausedTotalMinutes()), c.getPausedAt(), now,
                calendars.forRule(rule)));
    }
}
