package com.gunasotrack.complaint.domain;

/**
 * What happened to a complaint, as written in its history. Filing is the first entry; the state machine's
 * actions (ACCEPT_AND_ASSIGN, RESOLVE, ...) are added with it in Phase 4.
 */
public enum ComplaintAction {
    FILE("Complaint filed");

    private final String label;

    ComplaintAction(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
