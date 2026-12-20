package com.gunasotrack.notification;

import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.notification.api.NotificationView;
import com.gunasotrack.user.User;
import com.gunasotrack.user.UserRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A user's own notifications. Nobody can read or mark anyone else's: other people's ids give 404. */
@Service
public class NotificationService {

    private final NotificationRepository notifications;
    private final UserRepository users;

    public NotificationService(NotificationRepository notifications, UserRepository users) {
        this.notifications = notifications;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public PageResponse<NotificationView> list(Long userId, boolean unreadOnly, int page, int size) {
        User user = users.getReferenceById(userId);
        PageRequest request = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, 50));
        return PageResponse.of(notifications.findForUser(userId, unreadOnly, request), n -> new NotificationView(
                n.getId(), n.getType(), n.getType().getIcon(), n.getMessage(),
                n.getComplaint() == null ? null : n.getComplaint().getTicketNo(),
                n.getComplaint() == null ? null : Notifier.pathFor(user, n.getComplaint()),
                n.isRead(), n.getCreatedAt()));
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long userId) {
        return notifications.countByUserIdAndReadFalse(userId);
    }

    /** Marking one that is already read is fine (the same request twice gives the same result). */
    @Transactional
    public void markRead(Long id, Long userId) {
        if (notifications.markRead(id, userId) == 0) {
            throw new NotFoundException("Notification not found.");
        }
    }

    @Transactional
    public void markAllRead(Long userId) {
        notifications.markAllRead(userId);
    }
}
