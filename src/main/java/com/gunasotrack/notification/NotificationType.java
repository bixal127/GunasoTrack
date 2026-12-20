package com.gunasotrack.notification;

/** What a notification is about (stored in notifications.type). The icon is a Bootstrap Icons name for the list. */
public enum NotificationType {
    COMPLAINT_RECEIVED("inbox"),
    NEW_COMPLAINT("inbox"),
    ASSIGNED("person-check"),
    WORK_STARTED("tools"),
    ON_HOLD("pause-circle"),
    RESUMED("play-circle"),
    RESOLUTION_REQUESTED("clipboard-check"),
    RESOLVED("check-circle"),
    CLOSED("check2-all"),
    REJECTED("x-circle"),
    MERGED("link-45deg"),
    REOPENED("arrow-counterclockwise"),
    APPEALED("megaphone"),
    ESCALATED("arrow-up-circle"),
    PRIORITY_RAISED("arrow-up-square"),
    LOW_RATING("star-half"),
    AUTO_CLOSE_REMINDER("alarm"),
    NEW_COMMENT("chat-left-text");

    private final String icon;

    NotificationType(String icon) {
        this.icon = icon;
    }

    public String getIcon() {
        return icon;
    }
}
