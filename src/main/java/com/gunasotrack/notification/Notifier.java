package com.gunasotrack.notification;

import com.gunasotrack.common.tx.AfterCommit;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.notification.MailNotifier.Mail;
import com.gunasotrack.user.Role;
import com.gunasotrack.user.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Delivers one message to a set of users: an in-app notification each, saved in the <em>current</em> transaction
 * (so a change that is rolled back leaves no notification behind), and an email each once that transaction has
 * committed (brief §11). Who gets what is decided by {@link ComplaintNotifications}.
 */
@Service
public class Notifier {

    private final NotificationRepository notifications;
    private final MailNotifier mail;
    private final String baseUrl;
    private final Clock clock;

    public Notifier(NotificationRepository notifications, MailNotifier mail,
                    @Value("${app.base-url}") String baseUrl, Clock clock) {
        this.notifications = notifications;
        this.mail = mail;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.clock = clock;
    }

    /**
     * @param except the person who caused the event (null for the system): they don't need telling
     */
    public void send(Collection<User> recipients, Complaint complaint, NotificationType type, String message,
                     Long except) {
        Map<Long, User> unique = new LinkedHashMap<>();
        recipients.stream().filter(Objects::nonNull).filter(User::isActive)
                .filter(u -> !u.getId().equals(except))
                .forEach(u -> unique.putIfAbsent(u.getId(), u));
        if (unique.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        List<Mail> mails = new ArrayList<>();
        for (User user : unique.values()) {
            notifications.save(new Notification(user, complaint, type, message, now));
            if (mail.isEnabled()) {
                mails.add(new Mail(user.getEmail(), user.getFullName(), complaint.getTicketNo() + ": "
                        + subjectFor(type), message, baseUrl + pathFor(user, complaint), "Open the complaint"));
            }
        }
        if (!mails.isEmpty()) {
            AfterCommit.run(() -> mails.forEach(mail::send));
        }
    }

    /**
     * Where a notification takes this user: the complaint's own page for its reporter and for staff, the public
     * tracking page for anyone else (a follower may not open someone else's complaint).
     */
    public static String pathFor(User user, Complaint complaint) {
        boolean reporter = complaint.getReporter().getId().equals(user.getId());
        return reporter || user.getRole() != Role.CITIZEN
                ? "/complaints/" + complaint.getId()
                : "/track/" + complaint.getTicketNo();
    }

    private static String subjectFor(NotificationType type) {
        return switch (type) {
            case COMPLAINT_RECEIVED -> "complaint received";
            case NEW_COMPLAINT -> "new complaint";
            case ASSIGNED -> "assigned";
            case WORK_STARTED -> "work started";
            case ON_HOLD -> "on hold";
            case RESUMED -> "work resumed";
            case RESOLUTION_REQUESTED -> "reported as fixed";
            case RESOLVED -> "fixed, please confirm";
            case CLOSED -> "closed";
            case REJECTED -> "rejected";
            case MERGED -> "joined with another complaint";
            case REOPENED -> "reopened";
            case APPEALED -> "appealed";
            case ESCALATED -> "escalated";
            case PRIORITY_RAISED -> "priority raised";
            case LOW_RATING -> "low rating";
            case AUTO_CLOSE_REMINDER -> "closes soon";
            case NEW_COMMENT -> "new comment";
        };
    }
}
