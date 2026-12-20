package com.gunasotrack.web;

import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.security.AppUserDetails;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Citizen pages for complaints. They render the frame; the page scripts load data from /api/v1/complaints.
 * URL rules: /complaints/new and /complaints/mine are for citizens; a complaint's page for anyone who may see it.
 */
@Controller
public class ComplaintPageController {

    private final ComplaintQueryService queries;

    public ComplaintPageController(ComplaintQueryService queries) {
        this.queries = queries;
    }

    @GetMapping("/complaints/new")
    public String fileForm() {
        return "citizen/file";
    }

    @GetMapping("/complaints/mine")
    public String mine() {
        return "citizen/mine";
    }

    /** A complaint the user may not see gives the 404 page, the same as one that doesn't exist (design D1). */
    @GetMapping("/complaints/{id:\\d+}")
    public String detail(@PathVariable Long id, @AuthenticationPrincipal AppUserDetails user, Model model) {
        queries.requireVisible(id, user);
        model.addAttribute("complaintId", id);
        return "complaint/detail";
    }
}
