package com.gunasotrack.complaint.escalation;

import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.notification.ComplaintNotifications;
import com.gunasotrack.notification.NotificationRepository;
import com.gunasotrack.notification.NotificationType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

/**
 * The "closes soon" reminder (brief §11): once per resolution, for a resolved complaint nobody has answered.
 * The row is locked first, so two runs at once send it only once; a reminder sent after the latest resolve
 * counts as sent.
 */
@Service
public class AutoCloseReminderService {

    private final ComplaintRepository complaints;
    private final NotificationRepository notifications;
    private final ComplaintNotifications notify;

    public AutoCloseReminderService(ComplaintRepository complaints, NotificationRepository notifications,
                                    ComplaintNotifications notify) {
        this.complaints = complaints;
        this.notifications = notifications;
        this.notify = notify;
    }

    /** @return true if a reminder was sent */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean remind(Long complaintId, Duration autoCloseAfter) {
        Complaint complaint = complaints.findForUpdate(complaintId).orElse(null);
        if (complaint == null || complaint.getStatus() != ComplaintStatus.RESOLVED
                || notifications.existsByComplaintIdAndTypeAndCreatedAtAfter(complaintId,
                        NotificationType.AUTO_CLOSE_REMINDER, complaint.getResolvedAt())) {
            return false;
        }
        notify.autoCloseSoon(complaint, complaint.getResolvedAt().plus(autoCloseAfter));
        return true;
    }
}
