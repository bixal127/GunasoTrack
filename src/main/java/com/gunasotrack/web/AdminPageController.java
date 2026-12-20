package com.gunasotrack.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * The administration pages. They only render the page frame: the data is loaded and changed by the page's
 * JavaScript through /api/v1/admin. The URL rules allow /admin/** to ADMIN only.
 */
@Controller
@RequestMapping("/admin")
public class AdminPageController {

    @GetMapping
    public String index() {
        return "redirect:/admin/users";
    }

    @GetMapping("/users")
    public String users() {
        return "admin/users";
    }

    @GetMapping("/organisation")
    public String organisation() {
        return "admin/organisation";
    }

    @GetMapping("/categories")
    public String categories() {
        return "admin/categories";
    }

    @GetMapping("/calendar")
    public String calendar() {
        return "admin/calendar";
    }
}
