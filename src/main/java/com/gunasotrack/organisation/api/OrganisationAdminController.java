package com.gunasotrack.organisation.api;

import com.gunasotrack.organisation.OrganisationService;
import com.gunasotrack.organisation.StaffAssignmentService;
import com.gunasotrack.organisation.api.OrganisationDtos.AssignmentRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.AssignmentResponse;
import com.gunasotrack.organisation.api.OrganisationDtos.DepartmentRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.DepartmentResponse;
import com.gunasotrack.organisation.api.OrganisationDtos.DepartmentUpdate;
import com.gunasotrack.organisation.api.OrganisationDtos.WardRequest;
import com.gunasotrack.organisation.api.OrganisationDtos.WardResponse;
import com.gunasotrack.organisation.api.OrganisationDtos.WardUpdate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

/**
 * Wards, departments and staff assignments. The URL rules already limit /api/v1/admin to ADMIN (and AUDITOR for
 * GET); the annotations repeat that here so the rule still holds if the URL rules ever change.
 */
@Tag(name = "Admin: organisation", description = "Wards, departments and staff assignments (ADMIN; AUDITOR may read)")
@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN', 'AUDITOR')")
public class OrganisationAdminController {

    private final OrganisationService organisation;
    private final StaffAssignmentService assignments;

    public OrganisationAdminController(OrganisationService organisation, StaffAssignmentService assignments) {
        this.organisation = organisation;
        this.assignments = assignments;
    }

    @Operation(summary = "List wards")
    @GetMapping("/wards")
    public List<WardResponse> wards() {
        return organisation.listWards();
    }

    @Operation(summary = "Create a ward")
    @PostMapping("/wards")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public WardResponse createWard(@Valid @RequestBody WardRequest request) {
        return organisation.createWard(request);
    }

    @Operation(summary = "Rename or deactivate a ward (never deleted)")
    @PutMapping("/wards/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public WardResponse updateWard(@PathVariable Long id, @Valid @RequestBody WardUpdate request) {
        return organisation.updateWard(id, request);
    }

    @Operation(summary = "List departments")
    @GetMapping("/departments")
    public List<DepartmentResponse> departments() {
        return organisation.listDepartments();
    }

    @Operation(summary = "Create a department")
    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public DepartmentResponse createDepartment(@Valid @RequestBody DepartmentRequest request) {
        return organisation.createDepartment(request);
    }

    @Operation(summary = "Rename or deactivate a department (never deleted)")
    @PutMapping("/departments/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public DepartmentResponse updateDepartment(@PathVariable Long id, @Valid @RequestBody DepartmentUpdate request) {
        return organisation.updateDepartment(id, request);
    }

    @Operation(summary = "A staff member's ward and department assignments")
    @GetMapping("/staff-assignments")
    public List<AssignmentResponse> assignments(@RequestParam Long userId) {
        return assignments.listForUser(userId);
    }

    @Operation(summary = "Assign a staff member to a ward and department")
    @PostMapping("/staff-assignments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public AssignmentResponse assign(@Valid @RequestBody AssignmentRequest request) {
        return assignments.assign(request);
    }

    /** Switches the assignment off (it is kept for the record). */
    @Operation(summary = "Switch an assignment off (kept for the record)")
    @DeleteMapping("/staff-assignments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void removeAssignment(@PathVariable Long id) {
        assignments.remove(id);
    }
}
