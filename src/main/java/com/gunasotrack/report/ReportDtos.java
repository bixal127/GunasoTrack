package com.gunasotrack.report;

import java.util.List;

/** What the report endpoints return, and what the monthly PDF is made from. */
public final class ReportDtos {

    private ReportDtos() {
    }

    public enum GroupBy { DEPARTMENT, WARD }

    /** {@code percent} is null when nothing was resolved in that group. */
    public record ComplianceRow(String name, long met, long total, Double percent) {
    }

    /** Average calendar hours from filing to resolved, over {@code resolved} complaints. */
    public record ResolutionRow(String name, Double averageHours, long resolved) {
    }

    public record CategoryRow(String name, long complaints) {
    }

    public record RatingRow(String name, Double averageRating, long ratings) {
    }

    public record MonthlyReport(String title, String scope, String period, long received, long resolved,
                                ComplianceRow compliance, ResolutionRow resolution, RatingRow rating,
                                List<ComplianceRow> complianceRows, List<ResolutionRow> resolutionRows,
                                List<CategoryRow> topCategories, List<RatingRow> ratingRows, String groupedBy) {
    }
}
