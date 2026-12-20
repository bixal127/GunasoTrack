package com.gunasotrack.complaint.escalation;

import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.escalation.EscalationService.Outcome;
import com.gunasotrack.complaint.workflow.TransitionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The background jobs (brief §7). Scheduling is switched on in {@code SchedulingConfig}; tests switch it off and
 * call {@link #checkDeadlines()} and {@link #closeResolved()} directly.
 *
 * <p>Each complaint is handled in its own transaction. If one fails (for example someone changed it at the same
 * moment), the error is logged and the job goes on; the next run picks that complaint up again.
 */
@Component
public class SlaScheduler {

    private static final Logger log = LoggerFactory.getLogger(SlaScheduler.class);

    private final ComplaintRepository complaints;
    private final EscalationService escalation;
    private final TransitionService transitions;
    private final Clock clock;
    private final int autoCloseAfterDays;
    private final AutoCloseReminderService reminders;
    private final int reminderBeforeDays;

    public SlaScheduler(ComplaintRepository complaints, EscalationService escalation, TransitionService transitions,
                        Clock clock, @Value("${app.auto-close.after-days}") int autoCloseAfterDays,
                        AutoCloseReminderService reminders,
                        @Value("${app.auto-close.reminder-before-days}") int reminderBeforeDays) {
        this.complaints = complaints;
        this.escalation = escalation;
        this.transitions = transitions;
        this.clock = clock;
        this.autoCloseAfterDays = autoCloseAfterDays;
        this.reminders = reminders;
        this.reminderBeforeDays = reminderBeforeDays;
    }

    @Scheduled(initialDelayString = "${app.escalation.initial-delay-ms}", fixedDelayString = "${app.escalation.interval-ms}")
    public void scheduledDeadlineCheck() {
        checkDeadlines();
    }

    @Scheduled(initialDelayString = "${app.escalation.initial-delay-ms}", fixedDelayString = "${app.auto-close.interval-ms}")
    public void scheduledAutoClose() {
        closeResolved();
        remindBeforeAutoClose();
    }

    /** Checks every complaint with a running deadline; returns how many ended each way. */
    public Map<Outcome, Integer> checkDeadlines() {
        Map<Outcome, Integer> counts = new EnumMap<>(Outcome.class);
        List<Long> ids = complaints.findIdsWithRunningDeadline();
        for (Long id : ids) {
            try {
                counts.merge(escalation.check(id), 1, Integer::sum);
            } catch (RuntimeException e) {
                // Includes a lost race on the unique (complaint, level) row: nothing was escalated twice.
                log.warn("Deadline check failed for complaint id {}; it will be retried on the next run: {}",
                        id, e.getMessage());
            }
        }
        if (counts.containsKey(Outcome.ESCALATED) || counts.containsKey(Outcome.CHANGED_MEANWHILE)) {
            log.info("Deadline check of {} complaints: {}", ids.size(), counts);
        }
        return counts;
    }

    /** Closes resolved complaints the citizen hasn't answered within the configured number of days. */
    public int closeResolved() {
        String note = "Closed automatically: no reply from the citizen within " + autoCloseAfterDays
                + " days of the fix.";
        int closed = 0;
        for (Long id : complaints.findIdsResolvedBefore(clock.instant().minus(Duration.ofDays(autoCloseAfterDays)))) {
            try {
                if (transitions.autoClose(id, clock.instant().minus(Duration.ofDays(autoCloseAfterDays)), note)) {
                    closed++;
                }
            } catch (RuntimeException e) {
                log.warn("Auto-close failed for complaint id {}; it will be retried on the next run: {}",
                        id, e.getMessage());
            }
        }
        if (closed > 0) {
            log.info("Auto-closed {} resolved complaints", closed);
        }
        return closed;
    }

    /** Reminds citizens a day (by default) before their resolved complaint closes on its own. */
    public int remindBeforeAutoClose() {
        Duration after = Duration.ofDays(autoCloseAfterDays);
        Instant resolvedBefore = clock.instant().minus(after).plus(Duration.ofDays(reminderBeforeDays));
        int sent = 0;
        for (Long id : complaints.findIdsResolvedBefore(resolvedBefore)) {
            try {
                if (reminders.remind(id, after)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn("Auto-close reminder failed for complaint id {}; it will be retried on the next run: {}",
                        id, e.getMessage());
            }
        }
        if (sent > 0) {
            log.info("Sent {} auto-close reminders", sent);
        }
        return sent;
    }
}
