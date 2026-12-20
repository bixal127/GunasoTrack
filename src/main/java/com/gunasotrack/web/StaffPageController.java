package com.gunasotrack.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Pages for municipal staff (SecurityConfig limits /staff/** to staff roles, admins and the auditor). */
@Controller
public class StaffPageController {

    /** The case list: its filters are in the address, so a link from the dashboard opens it filtered. */
    @GetMapping("/staff/complaints")
    public String complaints() {
        return "staff/complaints";
    }

    /** Reports: SecurityConfig lets in department heads, admins and the auditor only. */
    @GetMapping("/staff/reports")
    public String reports() {
        return "staff/reports";
    }
}
