package com.gunasotrack.report;

import com.gunasotrack.complaint.ComplaintRepository;
import com.gunasotrack.complaint.domain.Complaint;
import com.gunasotrack.complaint.domain.ComplaintStatus;
import com.gunasotrack.complaint.duplicate.ComplaintFollowerRepository;
import com.gunasotrack.complaint.search.ComplaintFilter;
import com.gunasotrack.complaint.search.ComplaintSearchService;
import com.gunasotrack.complaint.search.ComplaintSort;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.report.ReportRows.Average;
import com.gunasotrack.report.ReportRows.Compliance;
import com.gunasotrack.report.ReportRows.Count;
import com.gunasotrack.report.api.DashboardDtos.Chart;
import com.gunasotrack.report.api.DashboardDtos.CriticalCase;
import com.gunasotrack.report.api.DashboardDtos.DashboardSummary;
import com.gunasotrack.report.api.DashboardDtos.Queue;
import com.gunasotrack.report.api.DashboardDtos.Series;
import com.gunasotrack.report.api.DashboardDtos.Stat;
import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.SlaStatus;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * Each role's dashboard (brief §12.4). Figures are SQL counts and GROUP BY queries; lists are the first page of
 * the staff list with a filter. Every figure respects what the user may see.
 */
@Service
public class DashboardService {

    /** Charts and percentages cover the last 30 days, today included; the trend line the last 6 months. */
    static final int PERIOD_DAYS = 30;
    static final int TREND_MONTHS = 6;
    static final int LIST_SIZE = 10;

    private static final List<ComplaintStatus> OPEN = List.of(ComplaintStatus.NEW, ComplaintStatus.ASSIGNED,
            ComplaintStatus.IN_PROGRESS, ComplaintStatus.ON_HOLD, ComplaintStatus.REOPENED);
    private static final List<ComplaintStatus> WITH_STAFF = List.of(ComplaintStatus.ASSIGNED,
            ComplaintStatus.IN_PROGRESS, ComplaintStatus.ON_HOLD, ComplaintStatus.REOPENED);
    private static final String OPEN_LINK = "status=NEW&status=ASSIGNED&status=IN_PROGRESS&status=ON_HOLD&status=REOPENED";
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);

    private final ComplaintSearchService search;
    private final ComplaintRepository complaints;
    private final ComplaintFollowerRepository followers;
    private final ReportQueries reports;
    private final StaffAssignmentRepository assignments;
    private final ZoneId zone;
    private final Clock clock;

    public DashboardService(ComplaintSearchService search, ComplaintRepository complaints,
                            ComplaintFollowerRepository followers, ReportQueries reports,
                            StaffAssignmentRepository assignments, ZoneId zone, Clock clock) {
        this.search = search;
        this.complaints = complaints;
        this.followers = followers;
        this.reports = reports;
        this.assignments = assignments;
        this.zone = zone;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DashboardSummary summary(AppUserDetails user) {
        return switch (user.getRole()) {
            case CITIZEN -> citizen(user);
            case FIELD_STAFF -> fieldStaff(user);
            case WARD_OFFICER -> wardOfficer(user);
            case DEPARTMENT_HEAD -> departmentHead(user);
            case ADMIN, AUDITOR -> municipality(user);
        };
    }

    // ---------------------------------------------------------------- roles

    private DashboardSummary citizen(AppUserDetails user) {
        Long me = user.getId();
        List<Stat> stats = List.of(
                new Stat("Open", count(complaints.countByReporterIdAndStatusIn(me, OPEN)), "primary", null),
                new Stat("Fixed, waiting for you",
                        count(complaints.countByReporterIdAndStatusIn(me, List.of(ComplaintStatus.RESOLVED))),
                        "warning", null),
                new Stat("Closed", count(complaints.countByReporterIdAndStatusIn(me, List.of(ComplaintStatus.CLOSED))),
                        "success", null),
                new Stat("Following", count(followers.countByUserId(me)), "secondary", null));
        return new DashboardSummary("CITIZEN", null, stats, null, List.of(), List.of());
    }

    private DashboardSummary fieldStaff(AppUserDetails user) {
        List<Stat> stats = List.of(
                stat("My open cases", filter(WITH_STAFF, null, false), user, "primary", "status=ASSIGNED&status=IN_PROGRESS&status=ON_HOLD&status=REOPENED"),
                stat("At risk", filter(WITH_STAFF, SlaStatus.AT_RISK, false), user, "warning", "slaStatus=AT_RISK"),
                stat("Overdue", filter(WITH_STAFF, SlaStatus.BREACHED, false), user, "danger", "slaStatus=BREACHED"));
        Queue queue = queue("My cases, due soonest first", "Nothing assigned to you right now.",
                "sort=DUE_SOONEST", filter(WITH_STAFF, null, false), ComplaintSort.DUE_SOONEST, user);
        return new DashboardSummary("FIELD_STAFF", null, stats, queue, List.of(), List.of());
    }

    private DashboardSummary wardOfficer(AppUserDetails user) {
        List<Stat> stats = List.of(
                stat("Open in my wards", filter(OPEN, null, false), user, "primary", OPEN_LINK),
                stat("Waiting to be assigned", filter(List.of(ComplaintStatus.NEW), null, false), user, "info", "status=NEW"),
                stat("At risk", filter(OPEN, SlaStatus.AT_RISK, false), user, "warning", "slaStatus=AT_RISK"),
                stat("Overdue", filter(OPEN, SlaStatus.BREACHED, false), user, "danger", "slaStatus=BREACHED"));
        Queue queue = queue("Waiting to be assigned, oldest first", "Every new complaint has been assigned.",
                "status=NEW&sort=OLDEST", filter(List.of(ComplaintStatus.NEW), null, false), ComplaintSort.OLDEST, user);
        return new DashboardSummary("WARD_OFFICER", null, stats, queue, List.of(), List.of());
    }

    private DashboardSummary departmentHead(AppUserDetails user) {
        ReportScope scope = ReportScope.of(user, assignments);
        Period period = lastDays(PERIOD_DAYS);
        List<Compliance> byWard = reports.complianceByWard(period.from(), period.to(), scope.all(), scope.ids(), null);
        List<Stat> stats = List.of(
                stat("Open in my department", filter(OPEN, null, false), user, "primary", OPEN_LINK),
                stat("Overdue", filter(OPEN, SlaStatus.BREACHED, false), user, "danger", "slaStatus=BREACHED"),
                stat("Escalated", filter(OPEN, null, true), user, "warning", "escalated=true&" + OPEN_LINK),
                new Stat("Fixed on time (30 days)", percent(byWard), "success", null));
        Queue queue = queue("Escalated to you, due soonest first", "Nothing is escalated right now.",
                "escalated=true&sort=DUE_SOONEST&" + OPEN_LINK, filter(OPEN, null, true), ComplaintSort.DUE_SOONEST, user);
        List<Count> workload = reports.openCasesPerStaff(scope.all(), scope.ids(), null);
        List<Chart> charts = List.of(
                chart("workload", "Open cases per field staff member", "bar", "cases", workload, Count::name,
                        c -> c.count().doubleValue(), "Cases", "Assigned, in progress, on hold or reopened."),
                chart("complianceByWard", "Fixed on time, by ward (last 30 days)", "bar", "%", byWard,
                        Compliance::name, Compliance::percent, "Fixed on time",
                        "Share of complaints resolved in the period that met their deadline."));
        return new DashboardSummary("DEPARTMENT_HEAD", period.label(), stats, queue, charts, critical(scope));
    }

    private DashboardSummary municipality(AppUserDetails user) {
        ReportScope scope = ReportScope.of(user, assignments);
        Period period = lastDays(PERIOD_DAYS);
        Period month = thisMonth();
        boolean all = scope.all();
        List<Long> ids = scope.ids();
        List<Compliance> byDepartment = reports.complianceByDepartment(period.from(), period.to(), all, ids, null);
        List<Average> satisfaction = reports.satisfactionByDepartment(period.from(), period.to(), all, ids, null);

        List<Stat> stats = List.of(
                new Stat("Received this month", count(reports.countReceived(month.from(), month.to(), all, ids, null)),
                        "primary", null),
                new Stat("Resolved this month", count(reports.countResolved(month.from(), month.to(), all, ids, null)),
                        "success", null),
                new Stat("Fixed on time (30 days)", percent(byDepartment), "info", null),
                new Stat("Average rating (30 days)", rating(satisfaction), "warning", null));

        List<Chart> charts = new ArrayList<>();
        charts.add(trend(all, ids));
        charts.add(chart("complianceByDepartment", "Fixed on time, by department (last 30 days)", "bar", "%",
                byDepartment, Compliance::name, Compliance::percent, "Fixed on time",
                "Share of complaints resolved in the period that met their deadline."));
        charts.add(chart("resolutionByWard", "Average time to fix, by ward (last 30 days)", "bar", "hours",
                reports.resolutionMinutesByWard(period.from(), period.to(), all, ids, null), Average::name,
                a -> round(a.average() / 60), "Hours", "From filing to resolved, in calendar hours."));
        charts.add(chart("topCategories", "Top categories this month", "bar", "complaints",
                reports.topCategories(month.from(), month.to(), all, ids, null, Limit.of(8)), Count::name,
                c -> c.count().doubleValue(), "Complaints", null));
        charts.add(chart("satisfactionByDepartment", "Citizen rating, by department (last 30 days)", "bar",
                "out of 5", satisfaction, Average::name, a -> round(a.average()), "Average rating", null));
        charts.add(chart("satisfactionByWard", "Citizen rating, by ward (last 30 days)", "bar", "out of 5",
                reports.satisfactionByWard(period.from(), period.to(), all, ids, null), Average::name,
                a -> round(a.average()), "Average rating", null));
        return new DashboardSummary(user.getRole().name(), period.label(), stats, null, charts, critical(scope));
    }

    // ---------------------------------------------------------------- pieces

    /** Received and resolved per month: one COUNT per month, with month edges in Nepal time. */
    private Chart trend(boolean all, List<Long> ids) {
        YearMonth current = YearMonth.from(LocalDate.now(clock.withZone(zone)));
        List<String> labels = new ArrayList<>();
        List<Double> received = new ArrayList<>();
        List<Double> resolved = new ArrayList<>();
        for (int i = TREND_MONTHS - 1; i >= 0; i--) {
            YearMonth m = current.minusMonths(i);
            Instant from = m.atDay(1).atStartOfDay(zone).toInstant();
            Instant to = m.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();
            labels.add(MONTH.format(m));
            received.add((double) reports.countReceived(from, to, all, ids, null));
            resolved.add((double) reports.countResolved(from, to, all, ids, null));
        }
        return new Chart("trend", "Received and resolved, last 6 months", "line", "complaints", labels,
                List.of(new Series("Received", received), new Series("Resolved", resolved)), null);
    }

    private List<CriticalCase> critical(ReportScope scope) {
        Instant now = clock.instant();
        List<Complaint> found = reports.mostOverdue(now, scope.all(), scope.ids(), null, Limit.of(LIST_SIZE));
        return found.stream().map(c -> {
            Instant due = c.getFirstRespondedAt() == null ? c.getFirstResponseDueAt() : c.getResolutionDueAt();
            return new CriticalCase(c.getId(), c.getTicketNo(), c.getTitle(), c.getDepartment().getName(),
                    c.getWard().getWardNo(), due, Duration.between(due, now).toMinutes(), c.getEscalationLevel());
        }).toList();
    }

    private static ComplaintFilter filter(List<ComplaintStatus> statuses, SlaStatus sla, boolean escalated) {
        return new ComplaintFilter(statuses, null, null, null, null, sla, false, escalated, null, null, null);
    }

    private Stat stat(String label, ComplaintFilter filter, AppUserDetails user, String tone, String link) {
        return new Stat(label, count(search.count(filter, user)), tone, "/staff/complaints?" + link);
    }

    private Queue queue(String title, String empty, String link, ComplaintFilter filter, ComplaintSort sort,
                        AppUserDetails user) {
        return new Queue(title, empty, "/staff/complaints?" + link,
                search.search(filter, sort, 0, LIST_SIZE, user).content());
    }

    private static <T> Chart chart(String id, String title, String type, String unit, List<T> rows,
                                   Function<T, String> label, Function<T, Double> value, String seriesLabel,
                                   String note) {
        return new Chart(id, title, type, unit, rows.stream().map(label).toList(),
                List.of(new Series(seriesLabel, rows.stream().map(value).toList())), note);
    }

    private static String count(long n) {
        return String.valueOf(n);
    }

    /** Overall share fixed on time, from the per-group rows; a dash when nothing was resolved. */
    static String percent(List<Compliance> rows) {
        long met = rows.stream().mapToLong(Compliance::met).sum();
        long total = rows.stream().mapToLong(Compliance::total).sum();
        return total == 0 ? "–" : Math.round(met * 100.0 / total) + "%";
    }

    /** Overall average rating, weighted by how many ratings each group has. */
    static String rating(List<Average> rows) {
        long n = rows.stream().mapToLong(Average::count).sum();
        if (n == 0) {
            return "–";
        }
        double sum = rows.stream().mapToDouble(a -> a.average() * a.count()).sum();
        return String.format(Locale.ROOT, "%.1f / 5", sum / n);
    }

    private static Double round(Double value) {
        return value == null ? null : Math.round(value * 10) / 10.0;
    }

    private Period lastDays(int days) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        return Period.of(today.minusDays(days - 1L), today, zone);
    }

    private Period thisMonth() {
        YearMonth m = YearMonth.from(LocalDate.now(clock.withZone(zone)));
        return Period.of(m.atDay(1), m.atEndOfMonth(), zone);
    }

    /** Dates in Nepal time, both included, as the [from, to) instants the queries take. */
    record Period(Instant from, Instant to, String label) {

        static Period of(LocalDate first, LocalDate last, ZoneId zone) {
            DateTimeFormatter f = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
            return new Period(first.atStartOfDay(zone).toInstant(), last.plusDays(1).atStartOfDay(zone).toInstant(),
                    f.format(first) + " – " + f.format(last));
        }
    }
}
