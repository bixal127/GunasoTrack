package com.gunasotrack.complaint.escalation;

import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.ComplaintSlaReader;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.history.ComplaintHistory;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.sla.SlaClock.Deadline;
import com.gunasotrack.sla.SlaClock.Reading;
import com.gunasotrack.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Checks one complaint's deadline and escalates it when needed (brief §7). The scheduler calls {@link #check} for
 * each complaint with a running deadline, each in its own transaction, so one failure doesn't stop the others.
 *
 * <p>Never twice, even if two runs overlap or a person acts at the same moment:
 * <ol>
 *   <li>a conditional update raises {@code escalation_level} only if it is still lower and the complaint's
 *       {@code version} is the one that was read; if not, this run does nothing and the next run looks again;</li>
 *   <li>the database refuses a second {@code escalations} row for the same complaint and level.</li>
 * </ol>
 * The level never goes down, so each level happens at most once per complaint.
 */
@Service
public class EscalationService {

    private static final Logger log = LoggerFactory.getLogger(EscalationService.class);

    public enum Outcome { UNCHANGED, STATUS_REFRESHED, ESCALATED, CHANGED_MEANWHILE }

    private final ComplaintRepository complaints;
    private final ComplaintSlaReader slaReader;
    private final EscalationRepository escalations;
    private final ComplaintHistoryRepository history;
    private final StaffAssignmentRepository assignments;
    private final Clock clock;
    private final double criticalMultiplier;
    private final ComplaintNotifications notifications;

    public EscalationService(ComplaintRepository complaints, ComplaintSlaReader slaReader,
                             EscalationRepository escalations, ComplaintHistoryRepository history,
                             StaffAssignmentRepository assignments, Clock clock,
                             @Value("${app.escalation.critical-multiplier}") double criticalMultiplier,
                             ComplaintNotifications notifications) {
        this.complaints = complaints;
        this.slaReader = slaReader;
        this.escalations = escalations;
        this.history = history;
        this.assignments = assignments;
        this.clock = clock;
        this.criticalMultiplier = criticalMultiplier;
        this.notifications = notifications;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Outcome check(Long complaintId) {
        Optional<Complaint> found = complaints.findDetail(complaintId);
        Instant now = clock.instant();
        Optional<Reading> running = found.flatMap(c -> slaReader.read(c, now));
        if (running.isEmpty()) {
            return Outcome.UNCHANGED;   // closed or resolved since the list was made
        }
        Complaint complaint = found.get();
        Reading reading = running.get();
        int from = complaint.getEscalationLevel();
        int target = EscalationPolicy.levelFor(reading, complaint.getSlaRule().getResolution(), criticalMultiplier);
        if (target <= from) {
            // Nothing to escalate; keep the stored status current for filters (design D12).
            return complaints.refreshSlaStatus(complaintId, reading.status()) > 0
                    ? Outcome.STATUS_REFRESHED : Outcome.UNCHANGED;
        }

        // Everything the rows below need is read before the update, which detaches the loaded complaint.
        ComplaintStatus status = complaint.getStatus();
        String ticketNo = complaint.getTicketNo();
        String department = complaint.getDepartment().getName();
        User officer = complaint.getAssignedOfficer();
        User head = assignments.findActiveHead(complaint.getDepartment().getId())
                .map(StaffAssignment::getUser).filter(User::isActive).orElse(null);

        if (complaints.raiseEscalationLevel(complaintId, complaint.getVersion(), target, reading.status()) == 0) {
            log.info("Complaint {} changed while being checked; it will be checked again on the next run", ticketNo);
            return Outcome.CHANGED_MEANWHILE;
        }
        for (int level = from + 1; level <= target; level++) {
            User to = switch (level) {
                case EscalationPolicy.AT_RISK -> officer;
                case EscalationPolicy.OVERDUE -> head;
                default -> null;   // critical: the auditor and admins see it on their list
            };
            escalations.save(new Escalation(complaint, level, reason(level, reading.deadline()), to, now));
            history.save(new ComplaintHistory(complaint, null, ComplaintAction.ESCALATE, status, status,
                    historyNote(level, department), now));
            notifications.escalated(complaint, level, head);
        }
        log.info("Escalated complaint {} from level {} to {} ({})", ticketNo, from, target, reading.status());
        return Outcome.ESCALATED;
    }

    /** For staff and the escalations table. */
    private String reason(int level, Deadline deadline) {
        String which = deadline == Deadline.FIRST_RESPONSE ? "first response" : "fix";
        return switch (level) {
            case EscalationPolicy.AT_RISK -> "At risk: 75% of the " + which + " time used.";
            case EscalationPolicy.OVERDUE -> "Overdue: the " + which + " deadline has passed.";
            default -> "Critical: the fix is overdue by at least " + criticalMultiplier + " times the fix time.";
        };
    }

    /** Shown in the history, citizens included: no names. */
    private static String historyNote(int level, String department) {
        return switch (level) {
            case EscalationPolicy.AT_RISK -> "Deadline at risk: flagged to the responsible officer.";
            case EscalationPolicy.OVERDUE -> "Deadline missed: escalated to the head of " + department + ".";
            default -> "Seriously overdue: marked critical for the Mayor's office.";
        };
    }
}
