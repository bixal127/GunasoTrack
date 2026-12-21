package com.gunasotrack.sla.api;

import com.gunasotrack.security.AppUserDetails;
import com.gunasotrack.sla.CalendarService;
import com.gunasotrack.sla.CategoryService;
import com.gunasotrack.sla.api.SlaDtos.CategoryRequest;
import com.gunasotrack.sla.api.SlaDtos.CategoryResponse;
import com.gunasotrack.sla.api.SlaDtos.CategoryUpdate;
import com.gunasotrack.sla.api.SlaDtos.HolidayRequest;
import com.gunasotrack.sla.api.SlaDtos.HolidayResponse;
import com.gunasotrack.sla.api.SlaDtos.OfficeDayResponse;
import com.gunasotrack.sla.api.SlaDtos.OfficeHoursUpdate;
import com.gunasotrack.sla.api.SlaDtos.SlaRuleRequest;
import com.gunasotrack.sla.api.SlaDtos.SlaRuleResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Categories, versioned SLA rules, office hours and holidays. */
@Tag(name = "Admin: SLA", description = "Categories, versioned SLA rules, office hours and holidays (ADMIN; AUDITOR may read)")
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
public class SlaAdminController {

    private final CategoryService categories;
    private final CalendarService calendar;

    public SlaAdminController(CategoryService categories, CalendarService calendar) {
        this.categories = categories;
        this.calendar = calendar;
    }

    @Operation(summary = "List categories with their current SLA rule")
    @GetMapping("/categories")
    public List<CategoryResponse> categories() {
        return categories.listCategories();
    }

    /** Creates the category together with version 1 of its SLA rule. */
    @Operation(summary = "Create a category with version 1 of its SLA rule")
    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public CategoryResponse createCategory(@Valid @RequestBody CategoryRequest request,
                                           @AuthenticationPrincipal AppUserDetails admin) {
        return categories.createCategory(request, admin.getId());
    }

    @Operation(summary = "Rename, re-route or deactivate a category")
    @PutMapping("/categories/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public CategoryResponse updateCategory(@PathVariable Long id, @Valid @RequestBody CategoryUpdate request) {
        return categories.updateCategory(id, request);
    }

    /** Every version of a category's SLA rule, newest first. */
    @Operation(summary = "Every version of a category's SLA rule, newest first")
    @GetMapping("/sla-rules")
    public List<SlaRuleResponse> slaRules(@RequestParam Long categoryId) {
        return categories.ruleVersions(categoryId);
    }

    /** Adds a NEW VERSION. There is deliberately no PUT or DELETE: old versions never change. */
    @Operation(summary = "Add a new SLA rule version (old versions never change; open complaints keep their snapshot)")
    @PostMapping("/sla-rules")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public SlaRuleResponse addSlaRuleVersion(@Valid @RequestBody SlaRuleRequest request,
                                             @AuthenticationPrincipal AppUserDetails admin) {
        return categories.addRuleVersion(request, admin.getId());
    }

    @Operation(summary = "Office hours for each day of the week")
    @GetMapping("/office-hours")
    public List<OfficeDayResponse> officeHours() {
        return calendar.officeHours();
    }

    @Operation(summary = "Change the office hours")
    @PutMapping("/office-hours")
    @PreAuthorize("hasRole('ADMIN')")
    public List<OfficeDayResponse> updateOfficeHours(@Valid @RequestBody OfficeHoursUpdate update) {
        return calendar.updateOfficeHours(update);
    }

    @Operation(summary = "Public holidays, optionally for one year")
    @GetMapping("/holidays")
    public List<HolidayResponse> holidays(@RequestParam(required = false) Integer year) {
        return calendar.holidays(year);
    }

    @Operation(summary = "Add a public holiday")
    @PostMapping("/holidays")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public HolidayResponse addHoliday(@Valid @RequestBody HolidayRequest request) {
        return calendar.addHoliday(request);
    }

    @Operation(summary = "Remove a public holiday")
    @DeleteMapping("/holidays/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void deleteHoliday(@PathVariable Long id) {
        calendar.deleteHoliday(id);
    }
}
