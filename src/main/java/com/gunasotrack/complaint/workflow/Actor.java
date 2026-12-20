package com.gunasotrack.complaint.workflow;

/**
 * How a user relates to one particular complaint. The access policy works out the set for a user (often empty,
 * sometimes more than one); the state machine only reads it.
 */
public enum Actor {
    /** The citizen who filed it. */
    OWNER,
    /** The field staff member it is assigned to. */
    ASSIGNED_STAFF,
    /** An officer of the complaint's ward and department. */
    WARD_OFFICER,
    /** The head of the complaint's department. */
    DEPARTMENT_HEAD,
    /** The application itself (scheduler, cascades). */
    SYSTEM
}
