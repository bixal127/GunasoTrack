package com.gunasotrack.report;

import com.gunasotrack.common.error.BusinessException;
import com.gunasotrack.common.error.NotFoundException;
import com.gunasotrack.organisation.DepartmentRepository;
import com.gunasotrack.organisation.StaffAssignmentRepository;
import com.gunasotrack.organisation.WardRepository;
import com.gunasotrack.report.ReportDtos.CategoryRow;
import com.gunasotrack.report.ReportDtos.ComplianceRow;
import com.gunasotrack.report.ReportDtos.GroupBy;
import com.gunasotrack.report.ReportDtos.MonthlyReport;
import com.gunasotrack.report.ReportDtos.RatingRow;
import com.gunasotrack.report.ReportDtos.ResolutionRow;
import com.gunasotrack.report.ReportRows.Average;
import com.gunasotrack.report.ReportRows.Compliance;
import com.gunasotrack.security.AppUserDetails;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Reports for department heads (their departments), admins and the auditor (brief §12.5): SLA compliance,
 * time to fix, top categories and the monthly PDF. All figures come from {@link ReportQueries}.
 */
@Service
public class ReportService {

    static final int MAX_DAYS = 366;

    private final ReportQueries reports;
    private final StaffAssignmentRepository assignments;
    private final DepartmentRepository departments;
    private final WardRepository wards;
    private final ZoneId zone;
    private final Clock clock;

    public ReportService(ReportQueries reports, StaffAssignmentRepository assignments,
                         DepartmentRepository departments, WardRepository wards, ZoneId zone, Clock clock) {
        this.reports = reports;
        this.assignments = assignments;
        this.departments = departments;
        this.wards = wards;
        this.zone = zone;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ComplianceRow> compliance(LocalDate from, LocalDate to, GroupBy groupBy, AppUserDetails user) {
        ReportScope scope = ReportScope.of(user, assignments);
        Range r = range(from, to);
        return compliance(r, groupBy, scope, null);
    }

    @Transactional(readOnly = true)
    public List<ResolutionRow> resolution(LocalDate from, LocalDate to, GroupBy groupBy, AppUserDetails user) {
        ReportScope scope = ReportScope.of(user, assignments);
        return resolution(range(from, to), groupBy, scope, null);
    }

    @Transactional(readOnly = true)
    public List<CategoryRow> categories(LocalDate from, LocalDate to, AppUserDetails user) {
        ReportScope scope = ReportScope.of(user, assignments);
        Range r = range(from, to);
        return reports.topCategories(r.from(), r.to(), scope.all(), scope.ids(), null, Limit.of(10)).stream()
                .map(c -> new CategoryRow(c.name(), c.count())).toList();
    }

    /** One month, optionally one ward and/or one department (a head: their own only). */
    @Transactional(readOnly = true)
    public MonthlyReport monthly(YearMonth month, Long wardId, Long departmentId, AppUserDetails user) {
        ReportScope scope = ReportScope.of(user, assignments).only(departmentId);
        Range r = new Range(month.atDay(1).atStartOfDay(zone).toInstant(),
                month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant());
        String wardName = wardId == null ? null : wards.findById(wardId)
                .map(w -> "Ward No. " + w.getWardNo()).orElseThrow(() -> new NotFoundException("Ward not found."));
        String scopeLabel = scopeLabel(scope, departmentId, wardName);
        // One department: compare its wards. Otherwise compare departments.
        GroupBy groupBy = departmentId != null || !scope.all() && scope.departmentIds().size() == 1
                ? GroupBy.WARD : GroupBy.DEPARTMENT;

        List<ComplianceRow> complianceRows = compliance(r, groupBy, scope, wardId);
        List<ResolutionRow> resolutionRows = resolution(r, groupBy, scope, wardId);
        List<RatingRow> ratingRows = (groupBy == GroupBy.WARD
                ? reports.satisfactionByWard(r.from(), r.to(), scope.all(), scope.ids(), wardId)
                : reports.satisfactionByDepartment(r.from(), r.to(), scope.all(), scope.ids(), wardId))
                .stream().map(a -> new RatingRow(a.name(), round(a.average()), a.count())).toList();
        List<CategoryRow> top = reports.topCategories(r.from(), r.to(), scope.all(), scope.ids(), wardId,
                Limit.of(5)).stream().map(c -> new CategoryRow(c.name(), c.count())).toList();

        String title = "Monthly report: " + DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH).format(month);
        return new MonthlyReport(title, scopeLabel, "1 to " + month.lengthOfMonth() + " "
                + DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH).format(month) + ", Nepal time",
                reports.countReceived(r.from(), r.to(), scope.all(), scope.ids(), wardId),
                reports.countResolved(r.from(), r.to(), scope.all(), scope.ids(), wardId),
                totalCompliance(complianceRows), totalResolution(resolutionRows), totalRating(ratingRows),
                complianceRows, resolutionRows, top, ratingRows, groupBy == GroupBy.WARD ? "ward" : "department");
    }

    // ---------------------------------------------------------------- pieces

    private List<ComplianceRow> compliance(Range r, GroupBy groupBy, ReportScope scope, Long wardId) {
        List<Compliance> rows = groupBy == GroupBy.WARD
                ? reports.complianceByWard(r.from(), r.to(), scope.all(), scope.ids(), wardId)
                : reports.complianceByDepartment(r.from(), r.to(), scope.all(), scope.ids(), wardId);
        return rows.stream().map(c -> new ComplianceRow(c.name(), c.met(), c.total(), c.percent())).toList();
    }

    private List<ResolutionRow> resolution(Range r, GroupBy groupBy, ReportScope scope, Long wardId) {
        List<Average> rows = groupBy == GroupBy.WARD
                ? reports.resolutionMinutesByWard(r.from(), r.to(), scope.all(), scope.ids(), wardId)
                : reports.resolutionMinutesByDepartment(r.from(), r.to(), scope.all(), scope.ids(), wardId);
        return rows.stream().map(a -> new ResolutionRow(a.name(), a.average() == null ? null
                : round(a.average() / 60), a.count())).toList();
    }

    private static ComplianceRow totalCompliance(List<ComplianceRow> rows) {
        long met = rows.stream().mapToLong(ComplianceRow::met).sum();
        long total = rows.stream().mapToLong(ComplianceRow::total).sum();
        return new ComplianceRow("All", met, total, total == 0 ? null : Math.round(met * 1000.0 / total) / 10.0);
    }

    private static ResolutionRow totalResolution(List<ResolutionRow> rows) {
        long n = rows.stream().mapToLong(ResolutionRow::resolved).sum();
        double sum = rows.stream().filter(x -> x.averageHours() != null)
                .mapToDouble(x -> x.averageHours() * x.resolved()).sum();
        return new ResolutionRow("All", n == 0 ? null : round(sum / n), n);
    }

    private static RatingRow totalRating(List<RatingRow> rows) {
        long n = rows.stream().mapToLong(RatingRow::ratings).sum();
        double sum = rows.stream().filter(x -> x.averageRating() != null)
                .mapToDouble(x -> x.averageRating() * x.ratings()).sum();
        return new RatingRow("All", n == 0 ? null : round(sum / n), n);
    }

    private String scopeLabel(ReportScope scope, Long departmentId, String wardName) {
        String department;
        if (scope.all()) {
            department = "All departments";
        } else {
            department = departments.findAllById(scope.departmentIds()).stream().map(d -> d.getName()).sorted()
                    .reduce((a, b) -> a + ", " + b).orElse("No department");
        }
        return wardName == null ? department + ", all wards" : department + ", " + wardName;
    }

    /** Dates in Nepal time, both included. Defaults: the last 30 days. */
    private Range range(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate last = to == null ? today : to;
        LocalDate first = from == null ? last.minusDays(29) : from;
        if (first.isAfter(last)) {
            throw new BusinessException("The start date must be on or before the end date.");
        }
        if (ChronoUnit.DAYS.between(first, last) >= MAX_DAYS) {
            throw new BusinessException("Choose a period of at most a year.");
        }
        return new Range(first.atStartOfDay(zone).toInstant(), last.plusDays(1).atStartOfDay(zone).toInstant());
    }

    private static Double round(Double value) {
        return value == null ? null : Math.round(value * 10) / 10.0;
    }

    private record Range(Instant from, Instant to) {
    }
}
