package com.gunasotrack.organisation.api;

import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.organisation.Department;
import com.gunasotrack.organisation.StaffAssignment;
import com.gunasotrack.organisation.Ward;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Request and response bodies of the wards, departments and staff-assignments admin API. */
public final class OrganisationDtos {

    private OrganisationDtos() {
    }

    public record WardRequest(
            @NotNull(message = "Enter the ward number.") @Min(value = 1, message = "Ward numbers start at 1.")
            @Max(value = 999, message = "Ward numbers go up to 999.") Integer wardNo,
            @NotBlank(message = "Enter the ward name.") @Size(max = 100) String name) {
    }

    /** The number of a ward never changes (complaints and tickets refer to it); the name and status can. */
    public record WardUpdate(
            @NotBlank(message = "Enter the ward name.") @Size(max = 100) String name,
            @NotNull Boolean active) {
    }

    public record WardResponse(Long id, int wardNo, String name, boolean active) {
        public static WardResponse from(Ward w) {
            return new WardResponse(w.getId(), w.getWardNo(), w.getName(), w.isActive());
        }
    }

    public record DepartmentRequest(
            @NotBlank(message = "Enter the department name.") @Size(max = 100) String name) {
    }

    public record DepartmentUpdate(
            @NotBlank(message = "Enter the department name.") @Size(max = 100) String name,
            @NotNull Boolean active) {
    }

    public record DepartmentResponse(Long id, String name, boolean active) {
        public static DepartmentResponse from(Department d) {
            return new DepartmentResponse(d.getId(), d.getName(), d.isActive());
        }
    }

    /** wardId is left out (null) for a department head, who covers every ward. */
    public record AssignmentRequest(
            @NotNull(message = "Choose a user.") Long userId,
            Long wardId,
            @NotNull(message = "Choose a department.") Long departmentId) {
    }

    public record AssignmentResponse(Long id, Long userId, AssignmentRole role, Long departmentId,
                                     String departmentName, Long wardId, Integer wardNo, boolean active) {
        public static AssignmentResponse from(StaffAssignment a) {
            Ward w = a.getWard();
            return new AssignmentResponse(a.getId(), a.getUser().getId(), a.getRole(), a.getDepartment().getId(),
                    a.getDepartment().getName(), w == null ? null : w.getId(), w == null ? null : w.getWardNo(),
                    a.isActive());
        }
    }
}
