package com.gunasotrack.organisation;

/** The part a staff member plays in one ward and department. */
public enum AssignmentRole {
    /** Ward officer: manages the department's complaints in one ward. */
    OFFICER,
    /** Field staff: works on complaints assigned to them in one ward. */
    FIELD_STAFF,
    /** Department head: covers the department in every ward (no ward). */
    HEAD
}
