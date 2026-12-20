package com.gunasotrack.report.api;

import com.gunasotrack.complaint.search.StaffComplaintRow;

import java.time.Instant;
import java.util.List;

/**
 * GET /api/v1/dashboard/summary: one shape for every role, so the page draws whatever it gets. Sections a role
 * doesn't have are empty lists or null.
 */
public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record DashboardSummary(String role, String periodLabel, List<Stat> stats, Queue queue,
                                   List<Chart> charts, List<CriticalCase> critical) {
    }

    /** A number with a link to the case list behind it (null for citizens' and computed figures). */
    public record Stat(String label, String value, String tone, String link) {
    }

    public record Queue(String title, String emptyText, String link, List<StaffComplaintRow> rows) {
    }

    /** For Chart.js: {@code type} is "bar" or "line"; one value per label in each series (null = no data). */
    public record Chart(String id, String title, String type, String unit, List<String> labels,
                        List<Series> series, String note) {
    }

    public record Series(String label, List<Double> values) {
    }

    public record CriticalCase(Long id, String ticketNo, String title, String departmentName, int wardNo,
                               Instant dueAt, long overdueMinutes, int escalationLevel) {
    }
}
