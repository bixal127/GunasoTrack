package com.gunasotrack.web;

import com.gunasotrack.security.AppUserDetails;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class HomeController {

    /** Public landing page: what GunasoTrack is and how it works. */
    @GetMapping("/")
    public String home() {
        return "public/home";
    }

    /** Starting page after sign-in. Its data comes from GET /api/v1/me (see dashboard.html). */
    @GetMapping("/dashboard")
    public String dashboard(@AuthenticationPrincipal AppUserDetails user, Model model) {
        model.addAttribute("roleLabel", user.getRole().getLabel());
        return "dashboard";
    }
}
