package com.gunasotrack.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Public tracking page (no sign-in). The script calls /api/v1/public/track/{ticketNo}. */
@Controller
public class TrackPageController {

    /** {@code ?ticket=} comes from the form on the home page. */
    @GetMapping("/track")
    public String track(@RequestParam(required = false) String ticket, Model model) {
        model.addAttribute("ticketNo", ticket);
        return "public/track";
    }

    /** A shareable link such as /track/GRV-2026-000123. */
    @GetMapping("/track/{ticketNo}")
    public String trackTicket(@PathVariable String ticketNo, Model model) {
        model.addAttribute("ticketNo", ticketNo);
        return "public/track";
    }
}
