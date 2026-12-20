package com.gunasotrack.sla;

/** How a complaint is doing against its active deadline (design D5). MET and MISSED are final outcomes. */
public enum SlaStatus {
    ON_TRACK("On track"),
    AT_RISK("At risk"),
    BREACHED("Overdue"),
    MET("Deadline met"),
    MISSED("Deadline missed");

    private final String label;

    SlaStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
