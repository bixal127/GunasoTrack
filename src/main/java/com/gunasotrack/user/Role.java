package com.gunasotrack.user;

/** What a user is allowed to do. Each user has exactly one role; staff scope comes from staff assignments. */
public enum Role {

    CITIZEN("Citizen"),
    FIELD_STAFF("Field staff"),
    WARD_OFFICER("Ward officer"),
    DEPARTMENT_HEAD("Department head"),
    ADMIN("Administrator"),
    AUDITOR("Auditor (Mayor's Office)");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** Municipal staff who work on complaints (not citizens, admins or auditors). */
    public boolean isStaff() {
        return this == FIELD_STAFF || this == WARD_OFFICER || this == DEPARTMENT_HEAD;
    }

    /** The authority name Spring Security checks, for example ROLE_WARD_OFFICER. */
    public String authority() {
        return "ROLE_" + name();
    }
}
