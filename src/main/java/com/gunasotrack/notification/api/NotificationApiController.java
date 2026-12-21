package com.gunasotrack.notification.api;

import com.gunasotrack.common.web.PageResponse;
import com.gunasotrack.notification.NotificationService;
import com.gunasotrack.security.AppUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's notifications (brief §11): the bell and the notifications page. */
@Tag(name = "Notifications", description = "The signed-in user's in-app notifications")
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationApiController {

    private final NotificationService notifications;

    public NotificationApiController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @Operation(summary = "List notifications, newest first")
    @GetMapping
    public PageResponse<NotificationView> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size,
                                               @AuthenticationPrincipal AppUserDetails user) {
        return notifications.list(user.getId(), unreadOnly, page, size);
    }

    /** For the number on the bell. */
    @Operation(summary = "Number of unread notifications (the bell)")
    @GetMapping("/unread-count")
    public UnreadCount unreadCount(@AuthenticationPrincipal AppUserDetails user) {
        return new UnreadCount(notifications.unreadCount(user.getId()));
    }

    @Operation(summary = "Mark one notification read")
    @PostMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user) {
        notifications.markRead(id, user.getId());
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Mark all notifications read")
    @PostMapping("/read-all")
    public ResponseEntity<Void> markAllRead(@AuthenticationPrincipal AppUserDetails user) {
        notifications.markAllRead(user.getId());
        return ResponseEntity.noContent().build();
    }

    public record UnreadCount(long count) {
    }
}
