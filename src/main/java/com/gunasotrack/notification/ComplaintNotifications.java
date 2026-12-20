package com.gunasotrack.notification;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Who hears about what (brief §11), and the words they get. Called inside the transaction that made the change,
 * after the change itself. Messages to citizens never name staff; messages to staff may.
 *
 * <p>"Citizens" of a complaint are its reporter and followers, plus those of complaints merged into it.
 */
@Component
public class ComplaintNotifications {

    private static final int EXCERPT = 200;

    private final Notifier notifier;
    private final UserRepository users;
    private final StaffAssignmentRepository assignments;
    private final DateTimeFormatter dateTime;
    private final int autoCloseAfterDays;

    public ComplaintNotifications(Notifier notifier, UserRepository users, StaffAssignmentRepository assignments,
                                  ZoneId zone,
                                  @Value("${app.auto-close.after-days}") int autoCloseAfterDays) {
        this.notifier = notifier;
        this.users = users;
        this.assignments = assignments;
        this.dateTime = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(zone);
        this.autoCloseAfterDays = autoCloseAfterDays;
    }

    /** A new complaint: a receipt for the citizen, and a heads-up for whoever it was sent to. */
    public void filed(Complaint c) {
        String t = c.getTicketNo();
        toCitizens(c, NotificationType.COMPLAINT_RECEIVED, "We received your complaint " + t + ". Keep this ticket "
                + "number to track it. You should hear from us by " + when(c.getFirstResponseDueAt()) + ".", null);
        toStaff(c, NotificationType.NEW_COMPLAINT, "New complaint " + t + " in Ward No. " + c.getWard().getWardNo()
                + ": " + c.getTitle(), c.getReporter().getId(), c.getAssignedOfficer());
    }

    /** After a status change (or REQUEST_RESOLUTION). {@code note} is the reason given, if any. */
    public void transition(Complaint c, ComplaintAction action, String note, Long actorId) {
        String t = c.getTicketNo();
        switch (action) {
            case ACCEPT_AND_ASSIGN -> {
                toCitizens(c, NotificationType.ASSIGNED, "Your complaint " + t
                        + " was accepted and given to a field team.", actorId);
                toStaff(c, NotificationType.ASSIGNED, t + " was assigned to you: " + c.getTitle(), actorId,
                        c.getAssignedStaff());
            }
            case REASSIGN -> toStaff(c, NotificationType.ASSIGNED, t + " was assigned to you: " + c.getTitle(),
                    actorId, c.getAssignedStaff());
            case START_WORK -> toCitizens(c, NotificationType.WORK_STARTED, "Work has started on " + t + ".", actorId);
            case PUT_ON_HOLD -> toCitizens(c, NotificationType.ON_HOLD, t + " is on hold" + reason(note)
                    + " The deadline is paused until work resumes.", actorId);
            case RESUME -> toCitizens(c, NotificationType.RESUMED, "Work on " + t + " has resumed.", actorId);
            case REQUEST_RESOLUTION -> toStaff(c, NotificationType.RESOLUTION_REQUESTED, "Field staff report " + t
                    + " as fixed. Check it and mark it resolved.", actorId, c.getAssignedOfficer());
            case RESOLVE -> toCitizens(c, NotificationType.RESOLVED, t + " was marked as fixed. Please confirm it, "
                    + "or reopen it if the problem is still there. Without a reply it closes automatically after "
                    + autoCloseAfterDays + " days.", actorId);
            case CONFIRM -> toStaff(c, NotificationType.CLOSED, "The citizen confirmed the fix for " + t
                    + ". It is now closed.", actorId, c.getAssignedOfficer(), c.getAssignedStaff());
            case AUTO_CLOSE -> toCitizens(c, NotificationType.CLOSED, t + " was closed automatically: there was no "
                    + "reply within " + autoCloseAfterDays + " days of the fix.", null);
            case REJECT -> toCitizens(c, NotificationType.REJECTED, t + " was rejected" + reason(note)
                    + " If you disagree, you can appeal once from the complaint's page.", actorId);
            case MARK_DUPLICATE -> toCitizens(c, NotificationType.MERGED, t + " reports the same problem as "
                    + c.getParent().getTicketNo() + ", so the two were joined. Updates now come from "
                    + c.getParent().getTicketNo() + ".", actorId);
            case REOPEN -> toStaff(c, NotificationType.REOPENED, "The citizen reopened " + t + reason(note),
                    actorId, c.getAssignedOfficer(), c.getAssignedStaff());
            case APPEAL -> toStaff(c, NotificationType.APPEALED, "The citizen appealed the rejection of " + t
                    + reason(note), actorId, c.getAssignedOfficer());
            // The main complaint's own notice covers merged ones (PARENT_CLOSED); the rest aren't transitions.
            case PARENT_CLOSED, FILE, ESCALATE, PRIORITY_BOOST -> {
            }
        }
    }

    /**
     * Brief §7: level 1 tells the officer and field staff, level 2 the department head and the citizen,
     * level 3 the admins.
     */
    public void escalated(Complaint c, int level, User head) {
        String t = c.getTicketNo();
        switch (level) {
            case 1 -> toStaff(c, NotificationType.ESCALATED, "Deadline at risk on " + t
                    + ": most of the time is used. Please act soon.", null, c.getAssignedOfficer(), c.getAssignedStaff());
            case 2 -> {
                toStaff(c, NotificationType.ESCALATED, t + " is overdue and has been escalated to you.", null, head);
                toCitizens(c, NotificationType.ESCALATED, t + " is taking longer than promised, so it has been "
                        + "escalated to the head of " + c.getDepartment().getName() + ".", null);
            }
            default -> notifier.send(users.findByRoleAndActiveTrue(Role.ADMIN), c, NotificationType.ESCALATED,
                    t + " is critically overdue: the fix is late by at least twice the time allowed.", null);
        }
    }

    /** Many people report the same problem (Phase 8): the officer and field staff should know. */
    public void priorityRaised(Complaint c, String note) {
        toStaff(c, NotificationType.PRIORITY_RAISED, c.getTicketNo() + ": " + note, null, c.getAssignedOfficer(),
                c.getAssignedStaff());
    }

    /** A citizen rated the service 2 or less (brief §12.3): the department head should look. */
    public void lowRating(Complaint c, int rating, String comment) {
        User head = assignments.findActiveHead(c.getDepartment().getId()).map(StaffAssignment::getUser).orElse(null);
        toStaff(c, NotificationType.LOW_RATING, "The citizen rated " + c.getTicketNo() + " " + rating + " out of 5"
                + (comment == null ? "." : ": " + excerpt(comment)), null, head);
    }

    /** A comment: staff replies go to the citizens, citizens' comments to the staff. Internal notes: nobody. */
    public void commented(Complaint c, Long authorId, boolean byCitizen, boolean internal, String body) {
        if (internal) {
            return;
        }
        String t = c.getTicketNo();
        if (byCitizen) {
            toStaff(c, NotificationType.NEW_COMMENT, "New comment from the citizen on " + t + ": " + excerpt(body),
                    authorId, c.getAssignedOfficer(), c.getAssignedStaff());
        } else {
            toCitizens(c, NotificationType.NEW_COMMENT, "New reply from the municipality on " + t + ": "
                    + excerpt(body), authorId);
        }
    }

    /** One reminder before auto-close (brief §11). */
    public void autoCloseSoon(Complaint c, Instant closesAt) {
        toCitizens(c, NotificationType.AUTO_CLOSE_REMINDER, c.getTicketNo() + " will be closed automatically on "
                + when(closesAt) + ". Please confirm the fix, or reopen it if the problem is still there.", null);
    }

    private void toCitizens(Complaint c, NotificationType type, String message, Long except) {
        notifier.send(users.findAllById(users.findCitizenIdsFor(c.getId())), c, type, message, except);
    }

    private void toStaff(Complaint c, NotificationType type, String message, Long except, User... staff) {
        List<User> recipients = new ArrayList<>(Arrays.asList(staff));
        notifier.send(recipients, c, type, message, except);
    }

    private String when(Instant instant) {
        return dateTime.format(instant);
    }

    private static String reason(String note) {
        if (note == null || note.isBlank()) {
            return ".";
        }
        String text = excerpt(note);
        return ": " + text + (text.matches(".*[.!?…]$") ? "" : ".");
    }

    private static String excerpt(String text) {
        String flat = text.strip().replaceAll("\\s+", " ");
        return flat.length() <= EXCERPT ? flat : flat.substring(0, EXCERPT - 1) + "…";
    }
}
