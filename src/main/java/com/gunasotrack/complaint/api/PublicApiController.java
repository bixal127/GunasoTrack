package com.gunasotrack.complaint.api;

import com.gunasotrack.complaint.ComplaintQueryService;
import com.gunasotrack.complaint.api.PublicDtos.CategoryOption;
import com.gunasotrack.complaint.api.PublicDtos.TrackResponse;
import com.gunasotrack.complaint.api.PublicDtos.WardOption;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** No sign-in needed. Tracking is rate limited per IP address (RateLimitFilter). */
@Tag(name = "Public", description = "No sign-in needed; tracking is rate limited per IP address")
@RestController
@RequestMapping("/api/v1/public")
public class PublicApiController {

    private final ComplaintQueryService queries;

    public PublicApiController(ComplaintQueryService queries) {
        this.queries = queries;
    }

    @Operation(summary = "Track a complaint by ticket number, without any personal details")
    @GetMapping("/track/{ticketNo}")
    public TrackResponse track(@PathVariable String ticketNo) {
        return queries.track(ticketNo);
    }

    @Operation(summary = "Active complaint categories, for the filing form")
    @GetMapping("/categories")
    public List<CategoryOption> categories() {
        return queries.categoryOptions();
    }

    @Operation(summary = "Active wards, for the filing form")
    @GetMapping("/wards")
    public List<WardOption> wards() {
        return queries.wardOptions();
    }
}
