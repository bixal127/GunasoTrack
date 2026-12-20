package com.gunasotrack.user.api;

import com.gunasotrack.organisation.AssignmentRole;
import com.gunasotrack.user.Role;

import java.util.List;

/** GET /api/v1/me: the signed-in user and the wards and departments they cover. */
public record MeResponse(Long id, String fullName, String email, Role role, String roleLabel,
                         List<Assignment> assignments) {

    /** wardNo and wardName are null for a department head (covers every ward). */
    public record Assignment(AssignmentRole role, Long departmentId, String departmentName,
                             Long wardId, Integer wardNo, String wardName) {
    }
}
