package com.gunasotrack.notification.api;

import com.gunasotrack.notification.NotificationType;

import java.time.Instant;

/** One notification as the bell list shows it. {@code link} is a path in this site, or null. */
public record NotificationView(Long id, NotificationType type, String icon, String message, String ticketNo,
                               String link, boolean read, Instant createdAt) {
}
