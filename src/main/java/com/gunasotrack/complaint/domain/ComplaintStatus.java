package com.gunasotrack.complaint.domain;

/** Where a complaint is in its lifecycle. The allowed moves between them are the state machine's job (Phase 4). */
public enum ComplaintStatus {
    NEW("New"),
    ASSIGNED("Assigned"),
    IN_PROGRESS("In progress"),
    ON_HOLD("On hold"),
    RESOLVED("Resolved"),
    CLOSED("Closed"),
    REOPENED("Reopened"),
    REJECTED("Rejected"),
    MERGED("Merged into another complaint");

    private final String label;

    ComplaintStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
