package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.api.PublicDtos.CategoryOption;
import com.gunasotrack.complaint.api.PublicDtos.TrackResponse;
import com.gunasotrack.complaint.api.PublicDtos.WardOption;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** No sign-in needed. Tracking is rate limited per IP address (RateLimitFilter). */
@RestController
@RequestMapping("/api/v1/public")
public class PublicApiController {

    private final ComplaintQueryService queries;

    public PublicApiController(ComplaintQueryService queries) {
        this.queries = queries;
    }

    @GetMapping("/track/{ticketNo}")
    public TrackResponse track(@PathVariable String ticketNo) {
        return queries.track(ticketNo);
    }

    @GetMapping("/categories")
    public List<CategoryOption> categories() {
        return queries.categoryOptions();
    }

    @GetMapping("/wards")
    public List<WardOption> wards() {
        return queries.wardOptions();
    }
}
