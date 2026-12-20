package com.gunasotrack.report;

/** Rows produced by the aggregation queries in {@link ReportQueries} (JPQL constructor expressions). */
public final class ReportRows {

    private ReportRows() {
    }

    /** SLA outcome of resolved complaints in a group: {@code met} of {@code total} were fixed in time. */
    public record Compliance(Long id, String name, Long met, Long total) {

        public Double percent() {
            return total == 0 ? null : Math.round(met * 1000.0 / total) / 10.0;
        }
    }

    /** An average over {@code count} rows (minutes to fix, or a 1–5 rating). */
    public record Average(Long id, String name, Double average, Long count) {
    }

    public record Count(Long id, String name, Long count) {
    }
}
