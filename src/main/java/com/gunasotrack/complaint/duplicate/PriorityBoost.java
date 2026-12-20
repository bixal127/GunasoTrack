package com.gunasotrack.complaint.duplicate;

import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintAction;
import com.gunasotrack.complaint.history.ComplaintHistory;
import com.gunasotrack.complaint.history.ComplaintHistoryRepository;
import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.user.UserRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Brief §9 (optional, included): when 5 or more people report the same problem (the reporter, followers, and the
 * reporters and followers of complaints merged into it), the priority goes up one level, once, with a history
 * entry. Sorting and dashboards only; deadlines stay as they are (design D9).
 *
 * <p>Call it with the complaint's row locked (follow and merge both do), so two people joining at the same
 * moment can't both raise it.
 */
@Component
public class PriorityBoost {

    public static final int PEOPLE = 5;

    private final UserRepository users;
    private final ComplaintHistoryRepository history;
    private final ComplaintNotifications notifications;

    public PriorityBoost(UserRepository users, ComplaintHistoryRepository history,
                         ComplaintNotifications notifications) {
        this.users = users;
        this.history = history;
        this.notifications = notifications;
    }

    /** @return true if the priority was raised now */
    public boolean applyIfDue(Complaint locked, Instant now) {
        users.flush();   // the count reads the database: write this transaction's changes (a merge, a follow) first
        int people = users.findCitizenIdsFor(locked.getId()).size();
        if (people < PEOPLE || history.existsByComplaintIdAndAction(locked.getId(), ComplaintAction.PRIORITY_BOOST)) {
            return false;
        }
        String from = locked.getPriority().name();
        if (!locked.raisePriority(now)) {
            return false;
        }
        String note = people + " people have reported this problem, so its priority was raised from "
                + label(from) + " to " + label(locked.getPriority().name()) + ".";
        history.save(new ComplaintHistory(locked, null, ComplaintAction.PRIORITY_BOOST, locked.getStatus(),
                locked.getStatus(), note, now));
        notifications.priorityRaised(locked, note);
        return true;
    }

    private static String label(String priority) {
        return priority.charAt(0) + priority.substring(1).toLowerCase(java.util.Locale.ROOT);
    }
}
