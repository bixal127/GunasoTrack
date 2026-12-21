package com.gunasotrack.report.api;

import com.gunasotrack.complaint.search.ComplaintFilter;
import com.gunasotrack.complaint.search.ComplaintListParams;
import com.gunasotrack.complaint.search.ComplaintSearchService;
import com.gunasotrack.report.CsvExporter;
import com.gunasotrack.report.MonthlyPdfReport;
import com.gunasotrack.report.ReportDtos.CategoryRow;
import com.gunasotrack.report.ReportDtos.ComplianceRow;
import com.gunasotrack.report.ReportDtos.GroupBy;
import com.gunasotrack.report.ReportDtos.ResolutionRow;
import com.gunasotrack.report.ReportService;
import com.gunasotrack.security.AppUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

/**
 * Reports (brief §12.5). Department heads see their own departments; admins and the auditor everything.
 * Dates are Nepal time, both ends included; the default period is the last 30 days.
 */
@Tag(name = "Reports", description = "SLA compliance, resolution time, PDF and CSV (department heads, admins, auditor)")
@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize("hasAnyRole('DEPARTMENT_HEAD', 'ADMIN', 'AUDITOR')")
public class ReportApiController {

    private final ReportService reports;
    private final MonthlyPdfReport pdf;
    private final ComplaintSearchService search;
    private final ZoneId zone;
    private final Clock clock;

    public ReportApiController(ReportService reports, MonthlyPdfReport pdf, ComplaintSearchService search,
                               ZoneId zone, Clock clock) {
        this.reports = reports;
        this.pdf = pdf;
        this.search = search;
        this.zone = zone;
        this.clock = clock;
    }

    @Operation(summary = "SLA compliance (met vs. missed), grouped by department or ward")
    @GetMapping("/sla-compliance")
    public List<ComplianceRow> compliance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "DEPARTMENT") GroupBy groupBy,
            @AuthenticationPrincipal AppUserDetails user) {
        return reports.compliance(from, to, groupBy, user);
    }

    @Operation(summary = "Average time to resolve, grouped by department or ward")
    @GetMapping("/resolution-time")
    public List<ResolutionRow> resolutionTime(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "DEPARTMENT") GroupBy groupBy,
            @AuthenticationPrincipal AppUserDetails user) {
        return reports.resolution(from, to, groupBy, user);
    }

    @Operation(summary = "Complaints per category")
    @GetMapping("/categories")
    public List<CategoryRow> categories(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @AuthenticationPrincipal AppUserDetails user) {
        return reports.categories(from, to, user);
    }

    /** {@code month=2026-12}; defaults to last month, the latest complete one. */
    @Operation(summary = "Monthly report as PDF (defaults to last month)")
    @GetMapping("/monthly.pdf")
    public ResponseEntity<byte[]> monthly(@RequestParam(required = false) YearMonth month,
                                          @RequestParam(required = false) Long wardId,
                                          @RequestParam(required = false) Long departmentId,
                                          @AuthenticationPrincipal AppUserDetails user) {
        YearMonth m = month == null ? YearMonth.now(clock.withZone(zone)).minusMonths(1) : month;
        byte[] body = pdf.render(reports.monthly(m, wardId, departmentId, user));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("gunasotrack-report-" + m + ".pdf").build().toString())
                .body(body);
    }

    /** The staff list with the same filters, as a spreadsheet (at most 10,000 rows). */
    @Operation(summary = "The case list with the same filters as CSV (at most 10,000 rows)")
    @GetMapping("/complaints.csv")
    public void complaintsCsv(@ModelAttribute ComplaintListParams params,
                              @AuthenticationPrincipal AppUserDetails user,
                              HttpServletResponse response) throws IOException {
        ComplaintFilter filter = params.filter();   // checks first: an error must not start a CSV
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename("gunasotrack-complaints-" + LocalDate.now(clock.withZone(zone)) + ".csv").build().toString());
        Writer out = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        out.write('\uFEFF');   // a BOM, so Excel reads the file as UTF-8
        CsvExporter csv = new CsvExporter(out, zone);
        csv.header();
        search.forEach(filter, params.sortOrDefault(), user, csv::row);
        out.flush();
    }
}
