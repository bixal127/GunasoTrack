package com.gunasotrack.report.api;

import com.gunasotrack.report.DashboardService;
import com.gunasotrack.report.api.DashboardDtos.DashboardSummary;
import com.gunasotrack.security.AppUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Dashboard", description = "Role-specific dashboard figures")
@RestController
public class DashboardApiController {

    private final DashboardService dashboards;

    public DashboardApiController(DashboardService dashboards) {
        this.dashboards = dashboards;
    }

    /** The signed-in user's dashboard: different figures for each role. */
    @Operation(summary = "The signed-in user's dashboard (different figures for each role)")
    @GetMapping("/api/v1/dashboard/summary")
    public DashboardSummary summary(@AuthenticationPrincipal AppUserDetails user) {
        return dashboards.summary(user);
    }
}
