package com.gunasotrack.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** The notifications page, for every signed-in user. The script loads /api/v1/notifications. */
@Controller
public class NotificationPageController {

    @GetMapping("/notifications")
    public String notifications() {
        return "notifications";
    }
}
